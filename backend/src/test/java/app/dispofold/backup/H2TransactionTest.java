package app.dispofold.backup;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import org.junit.jupiter.api.Test;

/**
 * Why a restore empties the real tables with DELETE and keeps the auxiliary schema's DDL outside its transaction: on
 * H2, TRUNCATE and DROP SCHEMA commit the open transaction, so a rollback would not bring the old rows back.
 */
class H2TransactionTest {

    static long count(Statement s, String sql) throws Exception {
        try (ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    @Test
    void truncateAndDropSchemaCommitButDeleteRollsBack() throws Exception {
        try (Connection c = DriverManager.getConnection("jdbc:h2:mem:h2transaction;DB_CLOSE_DELAY=-1");
                Statement s = c.createStatement()) {
            s.execute("create table t (i int primary key)");
            s.execute("insert into t values (1)");
            s.execute("create schema aux");
            c.setAutoCommit(false);

            s.execute("insert into t values (2)");
            s.execute("truncate table t");
            c.rollback();
            assertThat(count(s, "select count(*) from t")).as("TRUNCATE committed").isZero();

            s.execute("insert into t values (3)");
            s.execute("drop schema aux cascade");
            c.rollback();
            assertThat(count(s, "select count(*) from t")).as("DROP SCHEMA committed the insert before it")
                    .isEqualTo(1);
            assertThat(count(s, "select count(*) from information_schema.schemata where schema_name = 'AUX'"))
                    .isZero();

            s.execute("delete from t");
            c.rollback();
            assertThat(count(s, "select count(*) from t")).as("DELETE rolled back").isEqualTo(1);
        }
    }
}
