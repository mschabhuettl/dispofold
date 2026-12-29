package app.dispofold.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import jakarta.inject.Inject;

import app.dispofold.store.FailingConnections.Fault;
import io.quarkus.test.junit.QuarkusTest;

/**
 * #81: a migration that fails while the rollback fails too. Flyway only logs the failed rollback and then sets
 * auto-commit back, which commits what is open. Measured on the database of the run (H2 or PostgreSQL) in a schema of
 * its own: the first statement of the second migration is written, the second one fails.
 */
@QuarkusTest
class FlywayRollbackTest {

    /** H2 folds names to upper case, PostgreSQL to lower case; Flyway creates the schema as it is given. */
    static final String SCHEMA = h2() ? "ROLLBACK_PROBE" : "rollback_probe";

    static boolean h2() {
        try (Connection c = FailingConnections.fresh()) {
            return FailingConnections.h2(c);
        } catch (java.sql.SQLException e) {
            throw new java.io.UncheckedIOException(new java.io.IOException(e));
        }
    }

    @Inject
    DataSource pool;

    @Inject
    Flyway ofTheApplication;

    @AfterEach
    void drop() throws Exception {
        try (Connection c = FailingConnections.fresh(); Statement s = c.createStatement()) {
            s.executeUpdate("drop schema if exists " + SCHEMA + " cascade");
        }
    }

    Flyway flyway(DataSource source) {
        return Flyway.configure().dataSource(source).locations("classpath:db/rollbackprobe").schemas(SCHEMA)
                .createSchemas(true).load();
    }

    long rows() throws Exception {
        return FailingConnections.freshCount("select count(*) from " + SCHEMA + ".probe");
    }

    @Test
    void aFailedMigrationWithAWorkingRollbackLeavesNothingOfItsFirstStatement() throws Exception {
        assertThatThrownBy(() -> flyway(pool).migrate()).isInstanceOf(Exception.class);
        assertThat(rows()).isZero();
    }

    @Test
    void flywayRunsOnTheGuardedConnections() {
        DataSource used = ofTheApplication.getConfiguration().getDataSource();
        assertThat(java.lang.reflect.Proxy.isProxyClass(used.getClass())).as(used.getClass().getName()).isTrue();
        assertThat(java.lang.reflect.Proxy.getInvocationHandler(used).getClass().getName())
                .startsWith(SafeRollbackDataSource.class.getName());
    }

    @Test
    void aFailedMigrationWhoseRollbackFailsLeavesNothingOfItsFirstStatement() throws Exception {
        List<Long> broken = new CopyOnWriteArrayList<>();
        assertThatThrownBy(() -> flyway(SafeRollbackDataSource.wrap(FailingConnections.failing(pool, broken, Fault.ROLLBACK_BEFORE))).migrate())
                .isInstanceOf(Exception.class);
        assertThat(rows()).as("rows of the half-applied migration").isZero();
    }
}
