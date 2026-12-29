package app.dispofold.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import app.dispofold.model.Period;
import app.dispofold.model.Plan;
import app.dispofold.model.PlanStatus;
import app.dispofold.store.FailingConnections.Fault;
import io.agroal.api.AgroalDataSource;
import io.quarkus.arc.ClientProxy;
import io.quarkus.test.junit.QuarkusTest;

/**
 * A write of the store that fails after its first statement: rolled back, or when the rollback fails its connection
 * closed, as given back to the pool as it is, the connection would get its auto-commit again, which commits what is
 * open. Each case here measures what stays in the database.
 */
@QuarkusTest
class StoreRollbackTest {

    @Inject
    Store store;

    @Inject
    AgroalDataSource pool;

    final List<Long> broken = new CopyOnWriteArrayList<>();

    DataSource was;

    @BeforeEach
    void keep() {
        was = ClientProxy.unwrap(store).dataSource;
    }

    @AfterEach
    void leaveAsFound() throws SQLException {
        ClientProxy.unwrap(store).dataSource = was;
        try (Connection c = FailingConnections.fresh(); Statement s = c.createStatement()) {
            s.executeUpdate("delete from plan where ym like '2041-%'");
            s.executeUpdate("delete from period where ym like '2041-%'");
            s.executeUpdate("delete from history where ym like '2041-%'");
            s.executeUpdate("delete from plugin_state where id = 'test-rollback'");
            s.executeUpdate("delete from session_epochs where username = 'test-rollback'");
        }
    }

    void fail(Fault... faults) {
        ClientProxy.unwrap(store).dataSource = FailingConnections.failing(was, broken, faults);
    }

    static Period period(String month) {
        return new Period(YearMonth.parse(month), List.of(), List.of(), List.of(), List.of());
    }

    static Plan plan(String month) {
        return new Plan("dispofold-plan", 1, YearMonth.parse(month), PlanStatus.SOLVED, "0hard/0medium/0soft", 1,
                Instant.parse("2041-01-01T00:00:00Z"), List.of(), null);
    }

    /** The connections whose rollback failed are gone, their sessions too. */
    void dropped() {
        assertThat(broken).isNotEmpty();
        for (long s : broken) {
            await("session " + s).atMost(Duration.ofSeconds(10)).until(() -> !FailingConnections.alive(s));
        }
    }

    @Test
    void aTransactionWhoseRollbackFailsCommitsNothingHalf() throws Exception {
        fail(Fault.ROLLBACK_BEFORE);
        assertThatThrownBy(() -> store.transaction(() -> {
            store.savePeriod(period("2041-10"));
            throw new IllegalStateException("after the first write");
        })).hasMessage("after the first write");
        assertThat(FailingConnections.freshCount("select count(*) from period where ym = '2041-10'")).isZero();
        dropped();
    }

    @Test
    void aMonthWhosePlanAndRollbackFailIsNotSavedWithoutIt() throws Exception {
        fail(Fault.PLAN_WRITE, Fault.ROLLBACK_BEFORE);
        assertThatThrownBy(() -> store.savePeriod(period("2041-11"), null, plan("2041-11"), 0, 0))
                .isInstanceOf(RuntimeException.class);
        assertThat(FailingConnections.freshCount("select count(*) from period where ym = '2041-11'")).isZero();
        dropped();
    }

    @Test
    void historyWhosePlanAndRollbackFailIsNotReplacedWithoutIt() throws Exception {
        try (Connection c = FailingConnections.fresh(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into history (person_id, ym, doc) values ('P-T', '2041-12', '{}')");
        }
        fail(Fault.PLAN_WRITE, Fault.ROLLBACK_BEFORE);
        assertThatThrownBy(() -> store.saveHistoryAndPlan(List.of(), plan("2041-12"), 0, 0))
                .isInstanceOf(RuntimeException.class);
        // its history was deleted first: still there
        assertThat(FailingConnections.freshCount("select count(*) from history where ym = '2041-12'")).isOne();
        dropped();
    }

    @Test
    void aTransactionWhoseRollbackThrowsAnErrorCommitsNothingHalfAndTheErrorComesWithTheCause() throws Exception {
        fail(Fault.ROLLBACK_ERROR);
        assertThatThrownBy(() -> store.transaction(() -> {
            store.savePeriod(period("2041-10"));
            throw new IllegalStateException("after the first write");
        })).isInstanceOf(FailingConnections.InjectedError.class).satisfies(e -> assertThat(e.getSuppressed())
                .extracting(Throwable::getMessage).contains("after the first write"));
        assertThat(FailingConnections.freshCount("select count(*) from period where ym = '2041-10'")).isZero();
        dropped();
    }

    @Test
    void aTransactionWhoseCommitFailsCommitsNothing() throws Exception {
        fail(Fault.COMMIT);
        assertThatThrownBy(() -> store.transaction(() -> store.savePeriod(period("2041-08"))))
                .isInstanceOf(IllegalStateException.class).hasRootCauseMessage("commit fails for the test");
        assertThat(FailingConnections.freshCount("select count(*) from period where ym = '2041-08'")).isZero();
    }

    @Test
    void aTransactionWhoseActionThrowsAnErrorAfterAWriteCommitsNothing() throws Exception {
        // no fault of the connection: the error comes from the action itself, after its first write
        assertThatThrownBy(() -> store.transaction(() -> {
            store.savePeriod(period("2041-11"));
            throw new FailingConnections.InjectedError("after the first write");
        })).isInstanceOf(FailingConnections.InjectedError.class);
        assertThat(FailingConnections.freshCount("select count(*) from period where ym = '2041-11'")).isZero();
    }

    @Test
    void aMonthWhosePlanAndRollbackThrowTheSameErrorIsNotSavedWithoutIt() throws Exception {
        FailingConnections.same = new FailingConnections.InjectedError("the same");
        fail(Fault.PLAN_SAME, Fault.ROLLBACK_SAME);
        assertThatThrownBy(() -> store.savePeriod(period("2041-06"), null, plan("2041-06"), 0, 0))
                .isSameAs(FailingConnections.same);
        assertThat(FailingConnections.freshCount("select count(*) from period where ym = '2041-06'")).isZero();
        dropped();
    }

    @Test
    void anErrorWhoseRollbackAndCloseFailTooReachesTheCallerAsTheError() {
        // the gap that stays, with an error: the caller gets the error, the failed cleaning up on it, and no
        // data.outcomeUnknown (what the data are then is not asserted: the connection was given back open)
        fail(Fault.PLAN_ERROR, Fault.ROLLBACK_BEFORE, Fault.DISCARD);
        assertThatThrownBy(() -> store.savePeriod(period("2041-02"), null, plan("2041-02"), 0, 0))
                .isInstanceOf(FailingConnections.InjectedError.class)
                .satisfies(e -> assertThat(e.getSuppressed()).extracting(Throwable::getMessage)
                        .containsExactly("rollback fails for the test", "close fails for the test"));
    }

    @Test
    void aTransactionWhoseCommitAnswerIsLostSaysTheOutcomeIsUnknown() {
        fail(Fault.COMMIT_LOST);
        assertThatThrownBy(() -> store.transaction(() -> store.savePeriod(period("2041-05"))))
                .isInstanceOf(Store.OutcomeUnknownException.class);
    }

    @Test
    void aMonthWhoseCommitAnswerIsLostSaysTheOutcomeIsUnknown() {
        fail(Fault.COMMIT_LOST);
        assertThatThrownBy(() -> store.savePeriod(period("2041-04"))).isInstanceOf(Store.OutcomeUnknownException.class);
    }

    @Test
    void historyWhosePlanThrowsAnErrorIsNotReplacedWithoutIt() throws Exception {
        try (Connection c = FailingConnections.fresh(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into history (person_id, ym, doc) values ('P-T', '2041-03', '{}')");
        }
        fail(Fault.PLAN_ERROR);
        assertThatThrownBy(() -> store.saveHistoryAndPlan(List.of(), plan("2041-03"), 0, 0))
                .isInstanceOf(FailingConnections.InjectedError.class);
        assertThat(FailingConnections.freshCount("select count(*) from history where ym = '2041-03'")).isOne();
    }

    @Test
    void aPluginStateWithAnErrorAfterItsWriteIsNotSaved() throws Exception {
        // a row to update: the update writes, then the error comes
        try (Connection c = FailingConnections.fresh(); Statement s = c.createStatement()) {
            s.executeUpdate("insert into plugin_state (id, enabled, settings_version, settings)"
                    + " values ('test-rollback', false, 0, '{}')");
        }
        fail(Fault.PLUGIN_STATE_ERROR_AFTER);
        assertThatThrownBy(() -> store.setPluginEnabled("test-rollback", true))
                .isInstanceOf(FailingConnections.InjectedError.class);
        assertThat(FailingConnections.freshCount(
                "select count(*) from plugin_state where id = 'test-rollback' and enabled = false")).isOne();
    }

    @Test
    void historyWithAPlanWhoseCommitAnswerIsLostSaysTheOutcomeIsUnknown() {
        fail(Fault.COMMIT_LOST);
        assertThatThrownBy(() -> store.saveHistoryAndPlan(List.of(), plan("2041-01"), 0, 0))
                .isInstanceOf(Store.OutcomeUnknownException.class);
    }

    @Test
    void aPluginStateWhoseCommitAnswerIsLostSaysTheOutcomeIsUnknown() {
        fail(Fault.COMMIT_LOST);
        assertThatThrownBy(() -> store.setPluginEnabled("test-rollback", true))
                .isInstanceOf(Store.OutcomeUnknownException.class);
    }

    @Test
    void aMonthWhoseStatementDoesNotCloseIsNotSavedAndSaysSo() throws Exception {
        // committed first, the month would be saved although the answer is a failure
        fail(Fault.CLOSE_AFTER_WRITE);
        assertThatThrownBy(() -> store.savePeriod(period("2041-12"))).isInstanceOf(RuntimeException.class);
        assertThat(FailingConnections.freshCount("select count(*) from period where ym = '2041-12'")).isZero();
    }

    @Test
    void aMonthWhosePlanThrowsAnErrorIsNotSavedWithoutIt() throws Exception {
        fail(Fault.PLAN_ERROR);
        assertThatThrownBy(() -> store.savePeriod(period("2041-07"), null, plan("2041-07"), 0, 0))
                .isInstanceOf(FailingConnections.InjectedError.class);
        assertThat(FailingConnections.freshCount("select count(*) from period where ym = '2041-07'")).isZero();
    }

    /**
     * Shows that the connection of a one-statement write is closed when its rollback fails (its session ends). It does
     * not show that anything half stays out: the failed statement wrote nothing. With a plain rollback in upsert2 it
     * turned red (measured in a review).
     */
    @Test
    void aPluginStateWhoseWriteAndRollbackFailDropsTheConnection() throws Exception {
        fail(Fault.PLUGIN_STATE_WRITE, Fault.ROLLBACK_BEFORE);
        assertThatThrownBy(() -> store.setPluginEnabled("test-rollback", true)).isInstanceOf(RuntimeException.class);
        assertThat(FailingConnections.freshCount("select count(*) from plugin_state where id = 'test-rollback'"))
                .isZero();
        dropped();
    }

    @Test
    void aFirstLogoutWhoseRowAnotherServerInsertedMeanwhileRaisesThatRow() throws Exception {
        // between the update that finds no row and the insert, another server of the same database inserts it
        ClientProxy.unwrap(store).dataSource = FailingConnections.proxy(DataSource.class, (p, m, a) -> {
            Object r = FailingConnections.call(was, m, a);
            if (!m.getName().equals("getConnection")) {
                return r;
            }
            return FailingConnections.proxy(Connection.class, (cp, cm, ca) -> {
                if (cm.getName().equals("prepareStatement")
                        && String.valueOf(ca[0]).startsWith("insert into session_epochs")) {
                    try (Connection c = FailingConnections.fresh(); Statement s = c.createStatement()) {
                        s.executeUpdate("insert into session_epochs (username, epoch) values ('test-rollback', 7)");
                    }
                }
                return FailingConnections.call(r, cm, ca);
            });
        });
        assertThat(store.raiseSessionEpoch("test-rollback")).isEqualTo(8);
        assertThat(FailingConnections.freshCount("select epoch from session_epochs where username = 'test-rollback'"))
                .isEqualTo(8);
    }

    @Test
    void moreClosedConnectionsThanThePoolHoldsLeaveItWorkingAndNoSessionBehind() throws Exception {
        store.savePeriod(period("2041-09"));
        long before = FailingConnections.sessions();
        // past the connections of the pool: a connection that did not come back would show
        int times = pool.getConfiguration().connectionPoolConfiguration().maxSize() + 10;
        fail(Fault.ROLLBACK_BEFORE);
        for (int i = 0; i < times; i++) {
            assertThatThrownBy(() -> store.transaction(() -> {
                store.savePeriod(period("2041-09"));
                throw new IllegalStateException("forced");
            })).hasMessage("forced");
            // the next call on the same thread gets a working connection, not the closed one, and so does another
            assertThat(store.period(YearMonth.parse("2041-09"))).isPresent();
            assertThat(CompletableFuture.supplyAsync(() -> store.period(YearMonth.parse("2041-09"))).get())
                    .isPresent();
        }
        ClientProxy.unwrap(store).dataSource = was;
        store.savePeriod(period("2041-09"));
        assertThat(broken).hasSize(times);
        await().atMost(Duration.ofSeconds(10)).until(() -> FailingConnections.sessions() <= before);
    }

    @Test
    void thePoolChecksEveryConnectionBeforeHandingItOut() {
        assertThat(pool.getConfiguration().connectionPoolConfiguration().validateOnBorrow()).isTrue();
    }
}
