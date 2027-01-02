package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.YearMonth;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.PlanAssignment;
import app.dispofold.model.PlanStatus;
import app.dispofold.store.HookedStore;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/** Closing a month and reopening the month before it at the same time keep the order of closed months. */
@QuarkusTest
@TestProfile(HookedStoreProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class NeighbourMonthsTest {

    static final YearMonth MONTH = YearMonth.of(2031, 3);
    static final YearMonth PREVIOUS = MONTH.minusMonths(1);

    @Inject
    ObjectMapper mapper;

    @Inject
    PlanService plans;

    @Inject
    javax.sql.DataSource dataSource;

    @AfterEach
    void cleanUp() throws Exception {
        HookedStore.afterPlanRead = null;
        FakePlanningFacade.endRuns(plans);
        // other tests import these months again
        for (YearMonth m : java.util.List.of(MONTH, PREVIOUS)) {
            if (plans.isClosed(m)) {
                plans.reopen(m);
            }
        }
        // a cell set in the month before stored a plan of it: the next class has no plan there (PlanFlowTest reads
        // where the previous duties come from)
        try (java.sql.Connection c = dataSource.getConnection(); java.sql.Statement s = c.createStatement()) {
            s.executeUpdate("delete from plan where ym = '" + PREVIOUS + "'");
        }
    }

    @Test
    void closingAMonthWhileTheMonthBeforeIsReopenedLeavesNoClosedMonthAfterAnOpenOne() throws Exception {
        FakePlanningFacade.solveMillis = 100;
        FakePlanningFacade.fail = false;
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(MONTH)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        PlanAssignment before = new PlanAssignment("P0002", PREVIOUS.atDay(10), "DR-N", false, true);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(before))
                .put("/api/plans/" + PREVIOUS + "/cells").then().statusCode(200);
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await("the end of the planning").atMost(FakePlanningFacade.STORED)
                .until(() -> !given().get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving"));
        given().post("/api/plans/" + PREVIOUS + "/finalize").then().statusCode(200);

        // right after closing MONTH has read that PREVIOUS is closed, another planner reopens PREVIOUS
        CompletableFuture<Void>[] reopening = new CompletableFuture[1];
        HookedStore.planReadMonth = PREVIOUS;
        HookedStore.afterPlanRead = () -> {
            reopening[0] = CompletableFuture.runAsync(() -> {
                try {
                    plans.reopen(PREVIOUS);
                } catch (RuntimeException refused) {
                    // refused because MONTH is closed by then: the order holds
                }
            });
            try {
                reopening[0].get(2, TimeUnit.SECONDS);
            } catch (TimeoutException waiting) {
                // the reopening waits for the closing
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        try {
            plans.closeMonth(MONTH, version(plans, MONTH));
        } catch (RuntimeException refused) {
            // refused because PREVIOUS is open by then: the order holds
        }
        reopening[0].get(FakePlanningFacade.STORED.toSeconds(), TimeUnit.SECONDS);

        boolean previousClosed = plans.plan(PREVIOUS).status() == PlanStatus.CLOSED;
        boolean monthClosed = plans.plan(MONTH).status() == PlanStatus.CLOSED;
        assertThat(monthClosed && !previousClosed).as("MONTH closed on top of an open PREVIOUS").isFalse();
    }

    private static String version(PlanService plans, java.time.YearMonth month) {
        java.time.Instant updated = plans.plan(month).updated();
        return updated == null ? "none" : updated.toString();
    }
}
