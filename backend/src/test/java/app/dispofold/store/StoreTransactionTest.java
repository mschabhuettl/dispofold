package app.dispofold.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import app.dispofold.api.FakeFacadeProfile;
import app.dispofold.model.Absence;
import app.dispofold.model.Period;
import app.dispofold.model.Plan;
import app.dispofold.model.PlanStatus;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/** {@link Store#transaction}: all or nothing, released after every end, invisible to others until the commit. */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
class StoreTransactionTest {

    @Inject
    Store store;

    @Inject
    DataSource dataSource;

    static Period period(YearMonth month, int absences) {
        return new Period(month, java.util.stream.IntStream.rangeClosed(1, absences)
                .mapToObj(d -> new Absence("P0001", month.atDay(d), "U")).toList(), List.of(), List.of(), List.of());
    }

    /** Whether the month is stored, read on a connection of its own. */
    boolean committed(YearMonth month) throws Exception {
        try (Connection c = dataSource.getConnection();
                PreparedStatement ps = c.prepareStatement("select count(*) from period where ym = ?")) {
            ps.setString(1, month.toString());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1) == 1;
            }
        }
    }

    @Test
    void anExceptionRollsBackAndReleasesTheThread() throws Exception {
        YearMonth failed = YearMonth.of(2043, 1);
        YearMonth after = YearMonth.of(2043, 2);
        assertThatThrownBy(() -> store.transaction(() -> {
            store.savePeriod(period(failed, 1));
            throw new IllegalStateException("broken");
        })).hasMessage("broken");
        assertThat(store.period(failed)).isEmpty();
        assertThat(committed(failed)).isFalse();
        // the thread is free again: the next call writes on a connection of its own and commits
        store.savePeriod(period(after, 1));
        assertThat(committed(after)).isTrue();
    }

    @Test
    void aTransactionInsideAnotherJoinsIt() throws Exception {
        YearMonth inner = YearMonth.of(2043, 3);
        YearMonth both = YearMonth.of(2043, 4);
        assertThatThrownBy(() -> store.transaction(() -> {
            store.transaction(() -> store.savePeriod(period(inner, 1)));
            throw new IllegalStateException("outer broken");
        })).hasMessage("outer broken");
        // the inner one did not commit on its own
        assertThat(committed(inner)).isFalse();
        store.transaction(() -> {
            store.transaction(() -> store.savePeriod(period(both, 1)));
            // not committed before the outer transaction ends
            assertThat(CompletableFuture.supplyAsync(() -> store.period(both)).join()).isEmpty();
            return null;
        });
        assertThat(committed(both)).isTrue();
    }

    @Test
    void othersReadTheCommittedStateAndWritersWait() throws Exception {
        YearMonth month = YearMonth.of(2043, 5);
        YearMonth other = YearMonth.of(2043, 6);
        store.savePeriod(period(month, 1));
        CompletableFuture<?>[] writer = new CompletableFuture<?>[1];
        // threads of its own: the common pool may be busy with what earlier test classes left (one thread on 2 cores)
        ExecutorService others = Executors.newCachedThreadPool();
        try {
            store.transaction(() -> {
                store.savePeriod(period(month, 2));
                // the transaction reads its own write
                assertThat(store.period(month).orElseThrow().absences()).hasSize(2);
                try {
                    // another thread reads the committed state, without waiting for the transaction
                    Period read = CompletableFuture.supplyAsync(() -> store.period(month).orElseThrow(), others)
                            .get(5, TimeUnit.SECONDS);
                    assertThat(read.absences()).hasSize(1);
                    // and the rules too
                    assertThat(CompletableFuture.supplyAsync(store::rules, others).get(5, TimeUnit.SECONDS)).isNotNull();
                    // another writer waits until the transaction ends
                    writer[0] = CompletableFuture.runAsync(() -> store.savePlan(new Plan(Plan.FORMAT, 1, other,
                            PlanStatus.STOPPED, null, 0, Instant.now(), List.of()), 0, 0), others);
                    Thread.sleep(300);
                    assertThat(writer[0].isDone()).isFalse();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                return null;
            });
            writer[0].get(5, TimeUnit.SECONDS);
            assertThat(store.plan(other)).isPresent();
            assertThat(store.period(month).orElseThrow().absences()).hasSize(2);
        } finally {
            others.shutdownNow();
        }
    }
}
