package app.dispofold.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import app.dispofold.store.FailingConnections.Fault;
import io.agroal.api.AgroalDataSource;
import io.quarkus.arc.ClientProxy;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

/**
 * Without the pool's check before handing out a connection: the data are still safe after a failed rollback, as that
 * hangs on closing the driver's connection; only the next call fails.
 */
@QuarkusTest
@TestProfile(StoreRollbackWithoutPoolCheckTest.WithoutPoolCheck.class)
class StoreRollbackWithoutPoolCheckTest {

    public static class WithoutPoolCheck implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.datasource.jdbc.validate-on-borrow", "false");
        }
    }

    @Inject
    Store store;

    @Inject
    AgroalDataSource pool;

    @AfterEach
    void leaveAsFound() throws SQLException {
        try (Connection c = FailingConnections.fresh(); Statement s = c.createStatement()) {
            s.executeUpdate("delete from plan where ym like '2041-%'");
            s.executeUpdate("delete from history where ym like '2041-%'");
        }
    }

    @Test
    void theDataStayAndOnlyTheNextCallFails() throws Exception {
        assertThat(pool.getConfiguration().connectionPoolConfiguration().validateOnBorrow()).isFalse();
        try (Connection c = FailingConnections.fresh(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into history (person_id, ym, doc) values ('P-T', '2041-08', '{}')");
        }
        Store real = ClientProxy.unwrap(store);
        DataSource was = real.dataSource;
        List<Long> broken = new CopyOnWriteArrayList<>();
        real.dataSource = FailingConnections.failing(was, broken, Fault.PLAN_WRITE, Fault.ROLLBACK_BEFORE);
        try {
            assertThatThrownBy(() -> store.saveHistoryAndPlan(List.of(), StoreRollbackTest.plan("2041-08"), 0, 0))
                    .isInstanceOf(RuntimeException.class);
        } finally {
            real.dataSource = was;
        }
        // its history was deleted first: still there
        assertThat(FailingConnections.freshCount("select count(*) from history where ym = '2041-08'")).isOne();
        assertThatThrownBy(() -> store.history()).isInstanceOf(RuntimeException.class);
    }
}
