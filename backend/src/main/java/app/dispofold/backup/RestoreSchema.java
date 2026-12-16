package app.dispofold.backup;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;

import com.fasterxml.jackson.core.JsonParser;

/**
 * The auxiliary schema every restore goes through: the migrations up to the schema version of the backup, its rows,
 * then the migrations up to the program's version. So a backup of an older version gets every later migration, data
 * migrations included, before anything reaches the real tables.
 */
@ApplicationScoped
public class RestoreSchema {

    /** The auxiliary schema; unquoted, so H2 stores it upper case and PostgreSQL lower case. */
    public static final String SCHEMA = "dispofold_restore";

    /** The program's migrations, as found when it was built. */
    @Inject
    Flyway flyway;

    @Inject
    DataSource dataSource;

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
            } catch (SQLException | IOException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
        migrate(MigrationVersion.LATEST);
        return loaded;
    }

    private void migrate(MigrationVersion target) throws SQLException {
        String schema;
        try (Connection c = dataSource.getConnection()) {
            // Flyway quotes the name: as the database stores the unquoted one used everywhere else
            schema = BackupTables.identifier(c.getMetaData(), SCHEMA);
        }
        // the program's configuration (with the migrations found at build time), on the auxiliary schema
        Flyway.configure(flyway.getConfiguration().getClassLoader()).configuration(flyway.getConfiguration())
                .schemas(schema).defaultSchema(schema).createSchemas(true).target(target).load().migrate();
    }
}
