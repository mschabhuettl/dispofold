package app.dispofold.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import app.dispofold.model.Plan;
import app.dispofold.model.PlanStatus;
import app.dispofold.store.Store;
import app.dispofold.store.StoreLimits;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/** The start marks plans left in SOLVING as stopped; one too long for that stays as it is, the start goes on. */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
class InterruptedPlanTest {

    static final YearMonth MONTH = YearMonth.of(2033, 3);

    @Inject
    PlanService plans;

    @Inject
    Store store;

    @Inject
    DataSource dataSource;

    @AfterEach
    void reset() throws Exception {
        StoreLimits.reset();
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate("delete from plan where ym = '" + MONTH + "'");
        }
    }

    String doc() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement();
                ResultSet rs = s.executeQuery("select doc from plan where ym = '" + MONTH + "'")) {
            assertThat(rs.next()).isTrue();
            return rs.getString(1);
        }
    }

    @Test
    void aPlanLeftSolvingThatIsTooLongToBeMarkedAsStoppedDoesNotStopTheStart() throws Exception {
        store.savePlan(new Plan(Plan.FORMAT, 1, MONTH, PlanStatus.SOLVING, "0hard/0soft", 1, Instant.now(),
                List.of()), 0, 0);
        String doc = doc();
        // marked as stopped it gets a stop reason and grows over the limit
        StoreLimits.set(doc.length());
        plans.resetInterrupted(null);
        assertThat(doc()).isEqualTo(doc);
    }
}
