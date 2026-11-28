package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.FixedAssignment;
import app.dispofold.model.Plan;
import app.dispofold.model.PlanAssignment;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;

/** A sick note from a plan cell with its undo, the solve modes and the mark of a printed or exported plan. */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class PlanAbsenceTest {

    static final YearMonth MONTH = YearMonth.of(2032, 5);

    @Inject
    ObjectMapper mapper;

    @Inject
    FakePlanningFacade facade;

    @BeforeEach
    void planned() throws Exception {
        FakePlanningFacade.solveMillis = 100;
        FakePlanningFacade.fail = false;
        FakePlanningFacade.finalHardViolations = 0;
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(MONTH)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
    }

    @AfterEach
    void waitForSolver() {
        await().atMost(Duration.ofSeconds(10)).until(() -> !facade.isSolving(MONTH) && !solving());
    }

    boolean solving() {
        return given().get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving");
    }

    Plan plan() {
        return mapper.convertValue(given().get("/api/plans/" + MONTH).then().statusCode(200).extract()
                .jsonPath().getMap("plan"), Plan.class);
    }

    long revision() {
        return given().get("/api/periods/" + MONTH).then().statusCode(200).extract().jsonPath().getLong("revision");
    }

    PlanAssignment cell(String personId, LocalDate date) {
        return plan().assignments().stream().filter(a -> a.personId().equals(personId) && a.date().equals(date))
                .findFirst().orElse(null);
    }

    String absence(String personId, LocalDate from, LocalDate to, long revision, boolean confirm) {
        return "{\"personId\":\"" + personId + "\",\"from\":\"" + from + "\",\"to\":\"" + to
                + "\",\"typeCode\":\"U\",\"revision\":" + revision + ",\"confirm\":" + confirm + "}";
    }

    /** The undo request from the answer of the sick note, as the page sends it. */
    String undo(String personId, LocalDate from, LocalDate to, JsonPath change) throws Exception {
        return mapper.writeValueAsString(Map.of("personId", personId, "from", from.toString(), "to", to.toString(),
                "revision", change.getLong("revision"), "absences", change.getList("absences"),
                "fixed", change.getList("fixed"), "cells", change.getList("cells")));
    }

    @Test
    void aSickNoteFreesTheDutiesAndTheUndoBringsThemBack() throws Exception {
        LocalDate from = MONTH.atDay(5);
        LocalDate to = MONTH.atDay(7);
        PlanAssignment pinned = new PlanAssignment("P0004", MONTH.atDay(6), "DR-N", false, true);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(pinned))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        List<PlanAssignment> before = plan().assignments();
        assertThat(cell("P0004", from).shiftId()).isEqualTo("AN-T");

        // a fixed duty in the range needs the confirm
        long rev = revision();
        given().contentType(ContentType.JSON).body(absence("P0004", from, to, rev, false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(409)
                .body("code", equalTo("absence.confirm")).body("params.count", equalTo(1));
        assertThat(plan().assignments()).isEqualTo(before);

        JsonPath change = given().contentType(ContentType.JSON).body(absence("P0004", from, to, rev, true))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(200)
                .body("revision", equalTo((int) rev + 1)).extract().jsonPath();
        assertThat(change.getList("cells")).hasSize(3);
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            assertThat(cell("P0004", d)).isEqualTo(new PlanAssignment("P0004", d, null, false, false));
        }
        // the absences are period data and credit the duties they replaced
        JsonPath period = given().get("/api/periods/" + MONTH).then().statusCode(200).extract().jsonPath();
        assertThat(period.getList("absences.findAll { it.personId == 'P0004' }.typeCode"))
                .containsExactly("U", "U", "U");
        assertThat(period.getList("absences.findAll { it.personId == 'P0004' }.replacedHours", Double.class))
                .containsExactly(12.0, 12.0, 12.0);
        assertThat(change.getList("period.absences")).hasSize(period.getList("absences").size());

        // the undo: the absences go, the cells come back with their pins
        given().contentType(ContentType.JSON).body(undo("P0004", from, to, change))
                .post("/api/plans/" + MONTH + "/absence/undo").then().statusCode(200)
                .body("revision", equalTo((int) rev + 2));
        assertThat(plan().assignments()).containsExactlyInAnyOrderElementsOf(before);
        assertThat(given().get("/api/periods/" + MONTH).then().extract().jsonPath()
                .getList("absences.findAll { it.personId == 'P0004' }")).isEmpty();
        // once only: the cells are no longer as the sick note left them
        given().contentType(ContentType.JSON).body(undo("P0004", from, to, change))
                .post("/api/plans/" + MONTH + "/absence/undo").then().statusCode(409)
                .body("code", equalTo("absence.undoGone"));
    }

    @Test
    void anUndoAfterTheInputsChangedIsRefused() throws Exception {
        LocalDate day = MONTH.atDay(14);
        JsonPath change = given().contentType(ContentType.JSON).body(absence("P0002", day, day, revision(), false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(200).extract().jsonPath();
        Plan after = plan();
        String period = given().get("/api/periods/" + MONTH).then().extract().asString();
        given().contentType(ContentType.JSON).header("If-Match", change.getLong("revision")).body(period)
                .put("/api/periods/" + MONTH).then().statusCode(200);
        given().contentType(ContentType.JSON).body(undo("P0002", day, day, change))
                .post("/api/plans/" + MONTH + "/absence/undo").then().statusCode(409)
                .body("code", equalTo("period.conflict"));
        assertThat(plan().assignments()).isEqualTo(after.assignments());
    }

    @Test
    void anUndoAfterTheGapWasFilledIsRefused() throws Exception {
        LocalDate day = MONTH.atDay(12);
        JsonPath change = given().contentType(ContentType.JSON).body(absence("P0002", day, day, revision(), false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(200).extract().jsonPath();
        // someone fills the freed cell (here the same person after a change of mind): the undo would overwrite it
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0002", day, "DR-T", false, true)))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        Plan now = plan();
        given().contentType(ContentType.JSON).body(undo("P0002", day, day, change))
                .post("/api/plans/" + MONTH + "/absence/undo").then().statusCode(409)
                .body("code", equalTo("absence.undoGone"));
        assertThat(plan().assignments()).isEqualTo(now.assignments());
    }

    @Test
    void anUndoBringsBackNothingThatNoLongerExists() throws Exception {
        LocalDate day = MONTH.atDay(16);
        JsonPath change = given().contentType(ContentType.JSON).body(absence("P0002", day, day, revision(), false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(200).extract().jsonPath();
        Plan after = plan();
        // as if the replaced absence's type had been removed from the master data since
        String gone = mapper.writeValueAsString(Map.of("personId", "P0002", "from", day.toString(), "to",
                day.toString(), "revision", change.getLong("revision"),
                "absences", List.of(Map.of("personId", "P0002", "date", day.toString(), "typeCode", "Q")),
                "fixed", List.of(), "cells", change.getList("cells")));
        given().contentType(ContentType.JSON).body(gone).post("/api/plans/" + MONTH + "/absence/undo").then()
                .statusCode(409).body("code", equalTo("absence.undoGone"));
        assertThat(plan().assignments()).isEqualTo(after.assignments());
        assertThat(revision()).isEqualTo(change.getLong("revision"));
    }

    @Test
    void aFixedEntryInTheRangeLeavesThePeriodAndComesBack() throws Exception {
        LocalDate first = MONTH.atDay(1);
        PlanAssignment before = cell("P0003", first);
        assertThat(before.shiftId()).isEqualTo("AN-T");
        long rev = revision();
        given().contentType(ContentType.JSON).body(absence("P0003", first, first, rev, false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(409)
                .body("code", equalTo("absence.confirm")).body("params.count", equalTo(1));
        JsonPath change = given().contentType(ContentType.JSON).body(absence("P0003", first, first, rev, true))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(200).extract().jsonPath();
        assertThat(mapper.convertValue(change.getList("fixed"), FixedAssignment[].class))
                .containsExactly(new FixedAssignment("P0003", first, "AN-T"));
        given().get("/api/periods/" + MONTH).then().body("fixed.size()", equalTo(0));
        assertThat(cell("P0003", first)).isEqualTo(new PlanAssignment("P0003", first, null, false, false));

        given().contentType(ContentType.JSON).body(undo("P0003", first, first, change))
                .post("/api/plans/" + MONTH + "/absence/undo").then().statusCode(200);
        given().get("/api/periods/" + MONTH).then().body("fixed.size()", equalTo(1))
                .body("fixed[0].shiftId", equalTo("AN-T"));
        assertThat(cell("P0003", first)).isEqualTo(before);
    }

    @Test
    void invalidSickNotesAndAClosedMonthAreRefused() throws Exception {
        long rev = revision();
        LocalDate day = MONTH.atDay(10);
        given().contentType(ContentType.JSON).body(absence("P0002", day, day.minusDays(1), rev, false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(400).body("code", equalTo("absence.range"));
        given().contentType(ContentType.JSON).body(absence("P0002", day, MONTH.plusMonths(1).atDay(1), rev, false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(400)
                .body("code", equalTo("cell.outsideMonth"));
        given().contentType(ContentType.JSON).body(absence("P0002", day, day, rev, false).replace("\"U\"", "\"Q\""))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(400)
                .body("code", equalTo("import.unknownAbsenceType"));
        given().contentType(ContentType.JSON).body(absence("P0002", day, day, rev - 1, false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(409)
                .body("code", equalTo("period.conflict"));
        Plan before = plan();

        // other tests may have left a plan of the previous month; it has to be closed first
        given().post("/api/plans/" + MONTH.minusMonths(1) + "/finalize");
        given().post("/api/plans/" + MONTH + "/finalize").then().statusCode(200);
        try {
            given().contentType(ContentType.JSON).body(absence("P0002", day, day, rev, false))
                    .post("/api/plans/" + MONTH + "/absence").then().statusCode(409)
                    .body("code", equalTo("plan.closed"));
            assertThat(plan().assignments()).isEqualTo(before.assignments());
        } finally {
            given().post("/api/plans/" + MONTH + "/reopen").then().statusCode(200);
        }
    }

    @Test
    void notWhileSolving() {
        FakePlanningFacade.solveMillis = 60_000;
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        LocalDate day = MONTH.atDay(10);
        given().contentType(ContentType.JSON).body(absence("P0002", day, day, revision(), false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(409).body("code", equalTo("plan.solving"));
        given().post("/api/plans/" + MONTH + "/stop").then().statusCode(200);
    }

    @Test
    void gapsOnlyReachesTheSolverAndNotWithAColdStart() {
        given().contentType(ContentType.JSON).body("{\"gapsOnly\": true, \"coldStart\": true}")
                .post("/api/plans/" + MONTH + "/solve").then().statusCode(400)
                .body("code", equalTo("request.solveOptions"));
        given().contentType(ContentType.JSON).body("{\"gapsOnly\": true}").post("/api/plans/" + MONTH + "/solve")
                .then().statusCode(202);
        assertThat(facade.lastOptions().gapsOnly()).isTrue();
        // the stored plan is the start, as for "Verbessern"
        assertThat(facade.lastInput().assignments()).hasSize(6 * 31);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        assertThat(facade.lastOptions().gapsOnly()).isFalse();
    }

    @Test
    void printingOrExportingMarksThePlanWithoutMakingItStale() throws Exception {
        // a month nobody printed yet; without a stored plan there is nothing to mark
        YearMonth month = MONTH.plusYears(1);
        given().post("/api/plans/" + month + "/issued").then().statusCode(204);
        given().get("/api/plans/" + month).then().body("issued", nullValue());
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0002", month.atDay(3), "DR-T", false, true)))
                .put("/api/plans/" + month + "/cells").then().statusCode(200);
        given().get("/api/plans/" + month).then().body("issued", nullValue());
        given().post("/api/plans/" + month + "/issued").then().statusCode(204);
        given().get("/api/plans/" + month).then().body("issued", notNullValue());

        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));
        String updated = plan().updated().toString();
        given().get("/api/plans/" + MONTH + "/export?format=json").then().statusCode(200);
        String exported = given().get("/api/plans/" + MONTH).then().body("issued", notNullValue())
                .body("stale", equalTo(false)).extract().path("issued");
        given().post("/api/plans/" + MONTH + "/issued").then().statusCode(204);
        given().get("/api/plans/" + MONTH).then().body("issued", notNullValue()).body("stale", equalTo(false));
        assertThat(given().get("/api/plans/" + MONTH).then().extract().<String> path("issued"))
                .isGreaterThanOrEqualTo(exported);
        // the plan itself is unchanged
        assertThat(plan().updated().toString()).isEqualTo(updated);
    }
}
