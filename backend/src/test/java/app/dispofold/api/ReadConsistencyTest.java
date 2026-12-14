package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;

import java.time.Duration;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.Absence;
import app.dispofold.model.Period;
import app.dispofold.store.HookedStore;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;

/** What one request reads stays one state when someone saves the planning month in between two of its reads. */
@QuarkusTest
@TestProfile(HookedStoreProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class ReadConsistencyTest {

    static final YearMonth MONTH = YearMonth.of(2031, 3);

    @Inject
    ObjectMapper mapper;

    @Inject
    FakePlanningFacade facade;

    @Inject
    Store store;

    @BeforeEach
    void importData() throws Exception {
        HookedStore.afterPeriodRead = null;
        FakePlanningFacade.solveMillis = 100;
        FakePlanningFacade.fail = false;
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(MONTH)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
    }

    @AfterEach
    void cleanUp() {
        HookedStore.afterPeriodRead = null;
        await().atMost(Duration.ofSeconds(10)).until(() -> !facade.isSolving(MONTH)
                && !given().get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving"));
    }

    /** Another planner's save of the month, with one more absence. */
    void saveAbsenceInBetween() {
        HookedStore.afterPeriodRead = () -> {
            Period p = store.period(MONTH).orElseThrow();
            List<Absence> absences = new ArrayList<>(p.absences());
            absences.add(new Absence("P0002", MONTH.atDay(20), "U"));
            store.savePeriod(new Period(MONTH, absences, p.wishes(), p.fixed(), p.previousDuties()));
        };
    }

    @Test
    void thePeriodComesWithTheRevisionOfItsContent() {
        JsonPath before = given().get("/api/periods/" + MONTH).then().statusCode(200).extract().jsonPath();
        long revision = before.getLong("revision");
        int absences = before.getList("absences").size();
        saveAbsenceInBetween();
        JsonPath read = given().get("/api/periods/" + MONTH).then().statusCode(200).extract().jsonPath();
        // either the state before the other save or the one after it, never the old content with the new revision
        if (read.getLong("revision") == revision) {
            assertThat(read.getList("absences")).hasSize(absences);
        } else {
            assertThat(read.getLong("revision")).isEqualTo(revision + 1);
            assertThat(read.getList("absences")).hasSize(absences + 1);
        }
    }

    @Test
    void aPlanSolvedOnTheInputBeforeAChangeIsStale() {
        saveAbsenceInBetween();
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10))
                .until(() -> !given().get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving"));
        assertThat(HookedStore.afterPeriodRead).isNull();
        // the run planned without the absence saved during its start: its plan is not current
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(true));
    }
}
