package app.dispofold.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

/** What the guarded connections do after a rollback that failed (see FlywayRollbackTest for a migration). */
class SafeRollbackDataSourceTest {

    final List<String> calls = new ArrayList<>();

    /** A guarded connection that records its calls and fails those named in {@code failing}. */
    Connection guarded(String... failing) throws SQLException {
        DataSource real = FailingConnections.proxy(DataSource.class,
                (p, m, a) -> RollbackOrDiscardTest.connection(calls, failing));
        return SafeRollbackDataSource.wrap(real).getConnection();
    }

    @Test
    void aConnectionWhoseRollbackWorkedIsGivenBackAsItIs() throws Exception {
        Connection c = guarded();
        c.rollback();
        c.setAutoCommit(true);
        c.close();
        assertThat(calls).containsExactly("rollback", "setAutoCommit", "close");
    }

    @Test
    void aConnectionWhoseRollbackFailedIsClosedBeforeItIsGivenBack() throws Exception {
        Connection c = guarded("rollback");
        assertThatThrownBy(c::rollback).hasMessage("rollback fails");
        c.close();
        // the first close is that of the driver's connection, the second gives it back
        assertThat(calls).containsExactly("rollback", "isClosed", "unwrap", "close", "close");
    }

    @Test
    void aConnectionWhoseRollbackFailedIsClosedInsteadOfCommitted() throws Exception {
        for (boolean commit : new boolean[] { true, false }) {
            calls.clear();
            Connection c = guarded("rollback");
            assertThatThrownBy(c::rollback).hasMessage("rollback fails");
            assertThatThrownBy(() -> {
                if (commit) {
                    c.commit();
                } else {
                    c.setAutoCommit(true);
                }
            }).isInstanceOf(SQLException.class).hasMessageContaining("the connection is closed");
            assertThat(calls).containsExactly("rollback", "isClosed", "unwrap", "close");
        }
    }

    @Test
    void aConnectionThatDoesNotCloseIsLoggedNotGivenBackAndNotCalledClosed() throws Exception {
        Connection c = guarded("rollback", "close");
        assertThatThrownBy(c::rollback).hasMessage("rollback fails");
        String log = RollbackOrDiscardTest.logged(SafeRollbackDataSource.class, () -> {
            assertThatThrownBy(() -> c.setAutoCommit(true)).isInstanceOf(SQLException.class)
                    .hasMessageContaining("did not close").hasMessageNotContaining("is closed");
            assertThatThrownBy(c::close).isInstanceOf(SQLException.class).hasMessageContaining("did not close");
        });
        assertThat(log).contains("close fails");
        assertThat(calls).doesNotContain("setAutoCommit").containsExactly("rollback", "isClosed", "unwrap", "close",
                "isClosed", "unwrap", "close");
    }
}
