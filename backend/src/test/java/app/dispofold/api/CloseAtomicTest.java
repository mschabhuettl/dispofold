package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.YearMonth;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.PlanStatus;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/** Closing and reopening store the history and the plan's status together or not at all. */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class CloseAtomicTest {

    static final YearMonth MONTH = YearMonth.of(2036, 4);

    @Inject
    ObjectMapper mapper;

    @Inject
    PlanService plans;

    @Inject
    Store store;

    @Inject
    DataSource dataSource;

    /** Makes every write of a plan document containing this text fail inside its transaction. */
    void failPlanWritesWith(String text) throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("alter table plan add constraint test_fail check (ym <> '" + MONTH + "' or doc not like '%"
                    + text + "%')");
        }
    }

    @AfterEach
    void dropFault() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("alter table plan drop constraint if exists test_fail");
        }
        if (plans.isClosed(MONTH)) {
            plans.reopen(MONTH);
        }
    }

    void solvedMonth() throws Exception {
        FakePlanningFacade.solveMillis = 100;
        FakePlanningFacade.fail = false;
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(MONTH)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10))
                .until(() -> !given().get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving"));
    }

    boolean hasHistory() {
        return store.history().stream().anyMatch(h -> MONTH.toString().equals(h.month()));
    }

    @Test
    void aFailedCloseStoresNoHistory() throws Exception {
        solvedMonth();
        failPlanWritesWith("\"CLOSED\"");
        assertThatThrownBy(() -> plans.closeMonth(MONTH, version(plans, MONTH))).isInstanceOf(RuntimeException.class);
        assertThat(plans.plan(MONTH).status()).isNotEqualTo(PlanStatus.CLOSED);
        assertThat(hasHistory()).as("history of a month that is not closed").isFalse();
    }

    @Test
    void aFailedReopenKeepsTheHistory() throws Exception {
        solvedMonth();
        plans.closeMonth(MONTH, version(plans, MONTH));
        failPlanWritesWith("\"REOPEN\"");
        assertThatThrownBy(() -> plans.reopen(MONTH)).isInstanceOf(RuntimeException.class);
        assertThat(plans.plan(MONTH).status()).isEqualTo(PlanStatus.CLOSED);
        assertThat(hasHistory()).as("history of a month that is still closed").isTrue();
    }

    private static String version(PlanService plans, java.time.YearMonth month) {
        java.time.Instant updated = plans.plan(month).updated();
        return updated == null ? "none" : updated.toString();
    }
}
