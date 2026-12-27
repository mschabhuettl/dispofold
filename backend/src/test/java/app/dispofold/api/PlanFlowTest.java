package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;

import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.Absence;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.Plan;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.PlanStatus;
import app.dispofold.model.PreviousDuty;
import app.dispofold.model.Rules;
import app.dispofold.model.StopReason;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;

@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class PlanFlowTest {

    static final YearMonth MONTH = YearMonth.of(2031, 3);

    @Inject
    ObjectMapper mapper;

    @Inject
    FakePlanningFacade facade;

    @Inject
    Store store;

    @Inject
    PlanService plans;

    @Inject
    javax.sql.DataSource dataSource;

    /** The budget of the default thoroughness (no limits in the configuration). */
    static final app.dispofold.planning.SolveBudget BUDGET =
            app.dispofold.planning.SolveBudget.of(app.dispofold.model.Thoroughness.NORMAL);

    @BeforeEach
    void importData() throws Exception {
        FakePlanningFacade.solveMillis = 100;
        FakePlanningFacade.fail = false;
        FakePlanningFacade.finalHardViolations = 0;
        FakePlanningFacade.analysisHardViolations = 0;
        FakePlanningFacade.timeLimitReached = false;
        FakePlanningFacade.wishesDefault = 10;
        FakePlanningFacade.rulesVersion = 1;
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(MONTH)))
                .post("/api/import/dataset?replace=true").then().statusCode(200)
                .body("people", equalTo(6)).body("months", equalTo(List.of(MONTH.toString())));
    }

    @AfterEach
    void waitForSolver() {
        await().atMost(Duration.ofSeconds(10)).until(() -> !facade.isSolving(MONTH) && !solving());
        // the fake is shared with the other test classes
        FakePlanningFacade.analysisHardViolations = 0;
        FakePlanningFacade.failAnalysis = false;
    }

    String planVersion() {
        return given().get("/api/plans/" + MONTH).then().extract().jsonPath().getString("plan.updated");
    }

    boolean solving() {
        return given().get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving");
    }

    Plan plan() throws Exception {
        return mapper.convertValue(given().get("/api/plans/" + MONTH).then().statusCode(200).extract()
                .jsonPath().getMap("plan"), Plan.class);
    }

    /** PUT /api/rules on the stored revision: the tests change the rules one after the other. */
    static ValidatableResponse putRules(String rules) {
        long revision = given().get("/api/rules").then().extract().jsonPath().getLong("revision");
        return given().contentType(ContentType.JSON).header("If-Match", revision).body(rules).put("/api/rules").then();
    }

    @Test
    void solveEditUnpinFinalize() throws Exception {
        given().contentType(ContentType.JSON).body("{\"seed\": 42, \"timeLimitSeconds\": 5}")
                .post("/api/plans/" + MONTH + "/solve").then().statusCode(202).body("solving", equalTo(true))
                .body("plan.status", equalTo("SOLVING"));
        assertThat(facade.lastOptions().seed()).isEqualTo(42);
        assertThat(facade.lastOptions().timeLimitSeconds()).isEqualTo(5);
        // reproducible by default: a move limit from the thoroughness of the rules, no stop on missing improvement
        assertThat(facade.lastOptions().moveLimit()).isEqualTo(BUDGET.moves());
        assertThat(facade.lastOptions().unimprovedSeconds()).isZero();
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());

        Plan solved = plan();
        assertThat(solved.status()).isEqualTo(PlanStatus.SOLVED);
        assertThat(solved.seed()).isEqualTo(42);
        assertThat(solved.score()).isEqualTo("0hard/0medium/-5soft");
        assertThat(solved.assignments()).hasSize(6 * 31);
        // history of the dataset reaches the solver
        assertThat(facade.lastInput().dataset().history()).extracting(HistoryEntry::personId).contains("P0001");

        // a planner sets a cell, then releases the pins
        PlanAssignment cell = new PlanAssignment("P0002", MONTH.atDay(5), "DR-N", false, true);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(cell))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        assertThat(plan().assignments()).contains(cell);
        // a cell sent with what the sender saw before is changed only while it still is that: otherwise 409, unchanged
        String seen = "\"expected\":{\"shiftId\":\"DR-N\",\"compRest\":false,\"pinned\":true}";
        String stale = "\"expected\":{\"shiftId\":null,\"compRest\":false,\"pinned\":false}";
        String other = "{\"personId\":\"P0002\",\"date\":\"" + MONTH.atDay(5) + "\",\"shiftId\":\"AN-T\",\"compRest\":false,\"pinned\":true,";
        given().contentType(ContentType.JSON).body(other + stale + "}")
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(409).body("code", equalTo("plan.cellConflict"));
        assertThat(plan().assignments()).contains(cell);
        given().contentType(ContentType.JSON).body(other + seen + "}")
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        assertThat(plan().assignments()).contains(new PlanAssignment("P0002", MONTH.atDay(5), "AN-T", false, true));
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(cell))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        // planner pins on a day fixed by the period stay pinned
        PlanAssignment fixed = new PlanAssignment("P0003", MONTH.atDay(1), "AN-T", false, true);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(fixed))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        given().header("If-Match", planVersion()).post("/api/plans/" + MONTH + "/unpin").then().statusCode(200);
        assertThat(plan().assignments()).contains(fixed)
                .contains(new PlanAssignment("P0002", MONTH.atDay(5), "DR-N", false, false));
        // "Plan fixieren": every duty and compensatory rest day pinned, free days stay open, nothing else changes
        PlanAssignment free = new PlanAssignment("P0004", MONTH.atDay(7), null, false, false);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(free))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        List<PlanAssignment> before = plan().assignments();
        given().header("If-Match", planVersion()).post("/api/plans/" + MONTH + "/pin").then().statusCode(200);
        List<PlanAssignment> after = plan().assignments();
        assertThat(after).containsExactlyInAnyOrderElementsOf(before.stream()
                .map(a -> new PlanAssignment(a.personId(), a.date(), a.shiftId(), a.compRest(),
                        a.pinned() || a.shiftId() != null || a.compRest()))
                .toList());
        assertThat(after).contains(free, new PlanAssignment("P0002", MONTH.atDay(5), "DR-N", false, true));
        given().header("If-Match", planVersion()).post("/api/plans/" + MONTH + "/unpin").then().statusCode(200);
        assertThat(plan().assignments()).contains(fixed)
                .contains(new PlanAssignment("P0002", MONTH.atDay(5), "DR-N", false, false));

        given().get("/api/plans/" + MONTH + "/analysis").then().statusCode(200)
                .body("people.personId", hasItem("P0002"));
        given().get("/api/plans/" + MONTH + "/people/P0002").then().statusCode(200)
                .body("stats.personId", equalTo("P0002"));
        given().get("/api/plans/" + MONTH + "/people/P9999").then().statusCode(404);
        given().get("/api/plans/" + MONTH + "/coverage/DR").then().statusCode(200).body("[0].areaId", equalTo("DR"));
        given().get("/api/plans/" + MONTH + "/coverage/XX").then().statusCode(404);

        // other tests may have left a plan of the previous month; it has to be closed first
        boolean previousClosed = given().post("/api/plans/" + MONTH.minusMonths(1) + "/finalize").then().extract()
                .statusCode() == 200;
        given().post("/api/plans/" + MONTH + "/finalize").then().statusCode(200)
                .body("find { it.personId == 'P0002' }.nights", equalTo(1))
                .body("find { it.personId == 'P0002' }.source", equalTo("plan"))
                // the contract hours of the month, for the person's own average limit
                .body("find { it.personId == 'P0002' }.weeklyHours", equalTo(40.0f));
        // a closed month is read-only until it is reopened
        given().get("/api/plans/" + MONTH).then().body("plan.status", equalTo("CLOSED"));
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(cell))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(409).body("code", equalTo("plan.closed"));
        given().post("/api/plans/" + MONTH + "/solve").then().statusCode(409).body("code", equalTo("plan.closed"));
        given().header("If-Match", planVersion()).post("/api/plans/" + MONTH + "/unpin").then().statusCode(409);
        given().header("If-Match", planVersion()).post("/api/plans/" + MONTH + "/pin").then().statusCode(409);
        given().contentType(ContentType.JSON).body(swap("P0002", 5, null, "P0004", 5, null))
                .post("/api/plans/" + MONTH + "/swap").then().statusCode(409).body("code", equalTo("plan.closed"));
        given().post("/api/plans/" + MONTH + "/finalize").then().statusCode(409);
        // finalized history is part of the next planning input
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH.plusMonths(1) + "/solve")
                .then().statusCode(202);
        assertThat(facade.lastInput().dataset().history())
                .anyMatch(h -> h.personId().equals("P0002") && h.month().equals(MONTH.toString()));
        // the absences of the neighbouring months reach the solver, for free days at the month boundary
        assertThat(facade.lastInput().dataset().periods()).anySatisfy(p -> {
            assertThat(p.month()).isEqualTo(MONTH);
            assertThat(p.absences()).extracting(Absence::personId).contains("P0001");
            assertThat(p.wishes()).isEmpty();
        });
        assertThat(facade.lastOptions().seed()).isEqualTo(1);
        assertThat(facade.lastOptions().timeLimitSeconds()).isEqualTo(BUDGET.seconds());
        await().atMost(Duration.ofSeconds(10)).until(() -> !facade.isSolving(MONTH.plusMonths(1)));
        // the closed month's plan gives the next month's previous duties
        assertThat(facade.lastInput().period().previousDuties())
                .contains(new PreviousDuty("P0002", MONTH.atDay(5), "DR-N"));

        given().post("/api/plans/" + MONTH + "/reopen").then().statusCode(200).body("plan.status", equalTo("STOPPED"))
                .body("plan.stopReason", equalTo("REOPEN"));
        // the list of months names why a stopped plan is stopped (the import extension tells a reopened month from one
        // with a few cells set by hand)
        given().get("/api/months").then().statusCode(200)
                .body("find { it.month == '" + MONTH + "' }.stopReason", equalTo("REOPEN"));
        given().post("/api/plans/" + MONTH + "/reopen").then().statusCode(409).body("code", equalTo("plan.notClosed"));
        if (previousClosed) {
            given().post("/api/plans/" + MONTH.minusMonths(1) + "/reopen").then().statusCode(200);
        }
    }

    /** The revision of the stored period, for a save based on it. */
    long revision() {
        return given().get("/api/periods/" + MONTH).then().statusCode(200).extract().jsonPath().getLong("revision");
    }

    @Test
    void aNewAbsenceInAPlannedMonthKeepsTheDutyItReplaced() throws Exception {
        String before = "{\"month\":null,\"absences\":[{\"personId\":\"P0004\",\"date\":\"" + MONTH.atDay(3)
                + "\",\"typeCode\":\"U\"}],\"wishes\":[],\"fixed\":[],\"previousDuties\":[]}";
        given().contentType(ContentType.JSON).header("If-Match", revision()).body(before)
                .put("/api/periods/" + MONTH).then().statusCode(200);
        Object first = given().get("/api/periods/" + MONTH).then().statusCode(200).extract().jsonPath()
                .get("absences[0].replacedHours");
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        Plan planned = plan();
        // after the planning: a new absence on a day with a duty and one on a day without
        LocalDate duty = planned.assignments().stream().filter(a -> a.personId().equals("P0004") && a.shiftId() != null
                && !a.date().equals(MONTH.atDay(3))).findFirst().orElseThrow().date();
        LocalDate free = planned.assignments().stream().filter(a -> a.personId().equals("P0004") && a.shiftId() == null)
                .map(PlanAssignment::date).findFirst().orElse(null);
        String shift = planned.assignments().stream().filter(a -> a.personId().equals("P0004") && a.date().equals(duty))
                .findFirst().orElseThrow().shiftId();
        StringBuilder absences = new StringBuilder("[{\"personId\":\"P0004\",\"date\":\"" + MONTH.atDay(3)
                + "\",\"typeCode\":\"U\"},{\"personId\":\"P0004\",\"date\":\"" + duty + "\",\"typeCode\":\"U\"}");
        if (free != null) {
            absences.append(",{\"personId\":\"P0004\",\"date\":\"" + free + "\",\"typeCode\":\"U\"}");
        }
        absences.append("]");
        given().contentType(ContentType.JSON).header("If-Match", revision()).body("{\"month\":null,\"absences\":"
                + absences + ",\"wishes\":[],\"fixed\":[],\"previousDuties\":[]}").put("/api/periods/" + MONTH)
                .then().statusCode(200);
        List<Map<String, Object>> stored = given().get("/api/periods/" + MONTH).then().statusCode(200).extract()
                .jsonPath().getList("absences");
        Map<LocalDate, Double> replaced = new HashMap<>();
        stored.forEach(a -> replaced.put(LocalDate.parse((String) a.get("date")),
                a.get("replacedHours") == null ? null : ((Number) a.get("replacedHours")).doubleValue()));
        // an absence that was there before keeps what it had (before a planning: nothing)
        assertThat(replaced.get(MONTH.atDay(3))).isEqualTo(first == null ? null : ((Number) first).doubleValue());
        assertThat(replaced.get(duty)).isEqualTo(shift.equals("DR-N") || shift.endsWith("-T") ? 12.0 : null);
        if (free != null) {
            assertThat(replaced.get(free)).isZero();
        }
    }

    @Test
    void staleSolveAndChangedPreviousMonthAreShown() throws Exception {
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false))
                .body("previousMonthChanged", equalTo(false)).body("previousFromPlan", equalTo(false));

        // another thoroughness says how long to search, not what a good plan is: the plan stays current, and the next
        // solve takes its budget
        String rules = given().get("/api/rules").then().extract().asString();
        String thorough = rules.replaceFirst("\\}$", ",\"thoroughness\":\"THOROUGH\"}");
        putRules(thorough).statusCode(200);
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        assertThat(facade.lastOptions().moveLimit())
                .isEqualTo(app.dispofold.planning.SolveBudget.of(app.dispofold.model.Thoroughness.THOROUGH).moves());
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        putRules(rules).statusCode(200);

        // the planning month changes after the solve: the plan is stale until it is solved again
        String period = "{\"month\":null,\"absences\":[{\"personId\":\"P0004\",\"date\":\"" + MONTH.atDay(12)
                + "\",\"typeCode\":\"U\"}],\"wishes\":[],\"fixed\":[],\"previousDuties\":[]}";
        given().contentType(ContentType.JSON).header("If-Match", revision()).body(period)
                .put("/api/periods/" + MONTH).then().statusCode(200);
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(true));
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));

        // an absence in the next month far from the boundary leaves the plan as it is; one next to it (free days
        // inside an absence look across the boundary) makes it stale
        YearMonth next = MONTH.plusMonths(1);
        long nextRevision = given().get("/api/periods/" + next).then().statusCode(200).extract().jsonPath()
                .getLong("revision");
        String far = "{\"month\":null,\"absences\":[{\"personId\":\"P0004\",\"date\":\"" + next.atDay(20)
                + "\",\"typeCode\":\"U\"}],\"wishes\":[],\"fixed\":[],\"previousDuties\":[]}";
        given().contentType(ContentType.JSON).header("If-Match", nextRevision).body(far)
                .put("/api/periods/" + next).then().statusCode(200);
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));
        nextRevision = given().get("/api/periods/" + next).then().statusCode(200).extract().jsonPath()
                .getLong("revision");
        String near = far.replace(next.atDay(20).toString(), next.atDay(1).toString());
        given().contentType(ContentType.JSON).header("If-Match", nextRevision).body(near)
                .put("/api/periods/" + next).then().statusCode(200);
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(true));
        nextRevision = given().get("/api/periods/" + next).then().statusCode(200).extract().jsonPath()
                .getLong("revision");
        given().contentType(ContentType.JSON).header("If-Match", nextRevision)
                .body("{\"month\":null,\"absences\":[],\"wishes\":[],\"fixed\":[],\"previousDuties\":[]}")
                .put("/api/periods/" + next).then().statusCode(200);
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));

        // the previous month gets a plan afterwards: its duties become the previous duties, and the change shows
        PlanAssignment before = new PlanAssignment("P0002", MONTH.minusMonths(1).atEndOfMonth(), "DR-N", false,
                true);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(before))
                .put("/api/plans/" + MONTH.minusMonths(1) + "/cells").then().statusCode(200);
        given().get("/api/plans/" + MONTH).then().body("previousMonthChanged", equalTo(true))
                .body("previousFromPlan", equalTo(true)).body("stale", equalTo(true));
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        assertThat(facade.lastInput().period().previousDuties())
                .containsExactly(new PreviousDuty("P0002", MONTH.minusMonths(1).atEndOfMonth(), "DR-N"));
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        given().get("/api/plans/" + MONTH).then().body("previousMonthChanged", equalTo(false));
    }

    @Test
    void coldStartKeepsOnlyThePins() throws Exception {
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        PlanAssignment pinned = new PlanAssignment("P0002", MONTH.atDay(5), "DR-N", false, true);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(pinned))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);

        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        assertThat(facade.lastInput().assignments()).hasSize(6 * 31);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());

        given().contentType(ContentType.JSON).body("{\"coldStart\": true}").post("/api/plans/" + MONTH + "/solve")
                .then().statusCode(202);
        assertThat(facade.lastInput().assignments()).isNotEmpty().contains(pinned)
                .allSatisfy(a -> assertThat(a.pinned()).isTrue());
    }

    @Test
    void exportsAreBlockedWhileSolving() throws Exception {
        FakePlanningFacade.solveMillis = 60_000;
        FakePlanningFacade.finalHardViolations = 2;
        FakePlanningFacade.analysisHardViolations = 2;
        given().post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
        given().get("/api/plans/" + MONTH + "/export?format=csv").then().statusCode(409)
                .body("code", equalTo("plan.solving"));
        given().post("/api/plans/" + MONTH + "/stop").then().statusCode(200);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        // The plan breaks hard rules: the export is marked.
        given().get("/api/plans/" + MONTH + "/export?format=csv").then().statusCode(200)
                .header("Content-Disposition", containsString("mit-verstoessen"))
                .body(containsString(" Regelverstöße, Plan nicht verwendbar"));
    }

    @Test
    void theExportCountsTheViolationsOfTheInputsAsTheyAreNow() {
        given().post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        given().get("/api/plans/" + MONTH + "/export?format=csv").then().statusCode(200)
                .header("Content-Disposition", not(containsString("mit-verstoessen")));
        // the plan was saved without violations; an input changed since (an absence on a day with a duty) breaks a
        // hard rule now
        FakePlanningFacade.analysisHardViolations = 3;
        given().get("/api/plans/" + MONTH + "/export?format=csv").then().statusCode(200)
                .header("Content-Disposition", containsString("mit-verstoessen"))
                .body(containsString("3 Regelverstöße, Plan nicht verwendbar"));
        given().get("/api/plans/" + MONTH + "/export?format=json").then().statusCode(200)
                .header("Content-Disposition", containsString("mit-verstoessen"));
        // without a count there is no file that could claim a plan without violations
        FakePlanningFacade.failAnalysis = true;
        given().get("/api/plans/" + MONTH + "/export?format=csv").then().statusCode(500);
    }

    @Test
    void aNewMonthSavedTwiceFromTheSameStateConflicts() throws Exception {
        YearMonth empty = YearMonth.of(2040, 2);
        given().get("/api/periods/" + empty).then().body("revision", equalTo(0));
        String period = "{\"month\":null,\"absences\":[],\"wishes\":[],\"fixed\":[],\"previousDuties\":[]}";
        // a new month starts just above the floor of the revisions (0 until a restore raises it)
        long floor;
        try (java.sql.Connection c = dataSource.getConnection(); java.sql.Statement s = c.createStatement();
                java.sql.ResultSet rs = s.executeQuery("select revision from revision_floor where id = 1")) {
            rs.next();
            floor = rs.getLong(1);
        }
        long created = given().contentType(ContentType.JSON).header("If-Match", 0).body(period)
                .put("/api/periods/" + empty).then().statusCode(200).extract().jsonPath().getLong("revision");
        assertThat(created).isEqualTo(floor + 1);
        given().contentType(ContentType.JSON).header("If-Match", 0).body(period).put("/api/periods/" + empty).then()
                .statusCode(409).body("code", equalTo("period.conflict"));
    }

    @Test
    void monthsAreClosedInOrderAndReopenedBackwards() throws Exception {
        YearMonth previous = MONTH.minusMonths(1);
        PlanAssignment before = new PlanAssignment("P0002", previous.atDay(10), "DR-N", false, true);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(before))
                .put("/api/plans/" + previous + "/cells").then().statusCode(200);
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());

        // the open previous month must be closed first
        given().post("/api/plans/" + MONTH + "/finalize").then().statusCode(409)
                .body("code", equalTo("plan.previousOpen"));
        given().post("/api/plans/" + previous + "/finalize").then().statusCode(200);
        given().post("/api/plans/" + MONTH + "/finalize").then().statusCode(200);
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));
        // reopening goes backwards
        given().post("/api/plans/" + previous + "/reopen").then().statusCode(409)
                .body("code", equalTo("plan.nextClosed"));
        given().post("/api/plans/" + MONTH + "/reopen").then().statusCode(200);
        given().post("/api/plans/" + previous + "/reopen").then().statusCode(200);
        // an unpin in the previous month changes no duty
        given().header("If-Match", given().get("/api/plans/" + previous).then().extract().jsonPath().getString("plan.updated")).post("/api/plans/" + previous + "/unpin").then().statusCode(200);
        given().get("/api/plans/" + MONTH).then().body("previousMonthChanged", equalTo(false));
    }

    @Test
    void aCellPinnedByAPlannerKeepsItsValueWhenTheFixedDutyChanges() throws Exception {
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        // P0003 has a fixed duty on day 1; the planner pins another value there
        PlanAssignment own = new PlanAssignment("P0003", MONTH.atDay(1), null, false, true);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(own))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        String period = "{\"month\":null,\"absences\":[],\"wishes\":[],\"previousDuties\":[],"
                + "\"fixed\":[{\"personId\":\"P0003\",\"date\":\"" + MONTH.atDay(1) + "\",\"shiftId\":\"DR-T\"}]}";
        given().contentType(ContentType.JSON).header("If-Match", revision()).body(period)
                .put("/api/periods/" + MONTH).then().statusCode(200);
        assertThat(plan().assignments()).contains(own);
    }

    @Test
    void moveLimitMakesTheRunReproducible() {
        given().contentType(ContentType.JSON).body("{\"seed\": 7, \"moveLimit\": 5000}")
                .post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
        assertThat(facade.lastOptions().moveLimit()).isEqualTo(5000);
        assertThat(facade.lastOptions().unimprovedSeconds()).isZero();
    }

    @Test
    void veryThoroughSearchesTenMillionMovesOrTwoHours() {
        String rules = given().get("/api/rules").then().extract().asString();
        putRules(rules.replaceFirst("\\}$", ",\"thoroughness\":\"VERY_THOROUGH\"}")).statusCode(200)
                .body("thoroughness", equalTo("VERY_THOROUGH"));
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        assertThat(facade.lastOptions().moveLimit()).isEqualTo(10_000_000);
        assertThat(facade.lastOptions().timeLimitSeconds()).isEqualTo(7200);
        // still a move budget: no stop on missing improvement, so a run that ends by its moves is reproducible
        assertThat(facade.lastOptions().unimprovedSeconds()).isZero();
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        putRules(rules).statusCode(200);
        // an unknown level is refused
        putRules(rules.replaceFirst("\\}$", ",\"thoroughness\":\"ENDLESS\"}")).statusCode(400);
    }

    @Test
    void aRunEndedByItsTimeLimitSaysSoUntilTheNextRun() {
        FakePlanningFacade.timeLimitReached = true;
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202).body("timeLimitReached", equalTo(false));
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        given().get("/api/plans/" + MONTH).then().body("timeLimitReached", equalTo(true));

        FakePlanningFacade.timeLimitReached = false;
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202).body("timeLimitReached", equalTo(false));
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        given().get("/api/plans/" + MONTH).then().body("timeLimitReached", equalTo(false));
    }

    @Test
    void aChangedDefaultWeightOrRulesVersionMakesThePlanStale() throws Exception {
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));

        // a new version with another default weight, the stored rules unchanged
        FakePlanningFacade.wishesDefault = 20;
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(true));
        FakePlanningFacade.wishesDefault = 10;
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));

        // a rule that counts differently with the same weights
        FakePlanningFacade.rulesVersion = 2;
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(true));
        FakePlanningFacade.rulesVersion = 1;

        // a weight set by hand: its default no longer counts, and storing the default itself changes nothing
        String rules = given().get("/api/rules").then().extract().asString();
        Rules own = mapper.readValue(rules, Rules.class);
        putRules(mapper.writeValueAsString(own.withWeights(Map.of("wishes", 10L)))).statusCode(200);
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));
        FakePlanningFacade.wishesDefault = 20;
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));
        putRules(rules).statusCode(200);
    }

    @Test
    void otherMonthsOfTheHabitsMakeThePlanStale() throws Exception {
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));

        String rules = given().get("/api/rules").then().extract().asString();
        Rules own = mapper.readValue(rules, Rules.class);
        putRules(mapper.writeValueAsString(own.withHabitMonths(12))).statusCode(200).body("habitMonths", equalTo(12));
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(true));
        putRules(mapper.writeValueAsString(own.withHabitMonths(13))).statusCode(400);
        putRules(rules).statusCode(200);
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));
    }

    @Test
    void showingTheDefaultMonthsOfTheHabitsDoesNotMakeThePlanStale() throws Exception {
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));

        // GET shows the effective value; sending it back unchanged stores nothing new
        String shown = given().get("/api/rules").then().body("habitMonths", equalTo(4)).extract().asString();
        putRules(shown).statusCode(200)
                .body("habitMonths", equalTo(4));
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));
    }

    @Test
    void savingTheDefaultShareOfAUsualLengthDoesNotMakeThePlanStale() throws Exception {
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));

        // the rules page sends the default share with every save: it is stored as no value, the plan stays current
        Rules own = mapper.readValue(given().get("/api/rules").then().extract().asString(), Rules.class);
        putRules(mapper.writeValueAsString(own.withUsualLengthPercent(Rules.DEFAULT_USUAL_LENGTH_PERCENT)))
                .statusCode(200);
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(false));
        assertThat(mapper.readValue(given().get("/api/rules").then().extract().asString(), Rules.class)
                .usualLengthPercent()).isNull();
        // another share makes it stale
        putRules(mapper.writeValueAsString(own.withUsualLengthPercent(10))).statusCode(200);
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(true));
        putRules(mapper.writeValueAsString(own)).statusCode(200);
    }

    @Test
    void changedFixedDutiesReachThePlan() throws Exception {
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());

        // the fixed duty of P0003 moves from day 1 to day 2
        String period = "{\"month\":null,\"absences\":[],\"wishes\":[],\"previousDuties\":[],"
                + "\"fixed\":[{\"personId\":\"P0003\",\"date\":\"" + MONTH.atDay(2)
                + "\",\"shiftId\":\"AN-T\"}]}";
        given().contentType(ContentType.JSON).header("If-Match", revision()).body(period)
                .put("/api/periods/" + MONTH).then().statusCode(200);
        assertThat(plan().assignments())
                .contains(new PlanAssignment("P0003", MONTH.atDay(2), "AN-T", false, true))
                .noneMatch(a -> a.personId().equals("P0003") && a.date().equals(MONTH.atDay(1)) && a.pinned());
    }

    @Test
    void editsAreLockedWhileSolvingAndStopKeepsBest() throws Exception {
        FakePlanningFacade.solveMillis = 60_000;
        given().post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
        given().post("/api/plans/" + MONTH + "/solve").then().statusCode(409);
        PlanAssignment cell = new PlanAssignment("P0002", MONTH.atDay(5), null, false, true);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(cell))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(409).body("error", containsString("läuft"));
        given().header("If-Match", planVersion()).post("/api/plans/" + MONTH + "/unpin").then().statusCode(409);
        given().header("If-Match", planVersion()).post("/api/plans/" + MONTH + "/pin").then().statusCode(409);
        given().contentType(ContentType.JSON).body(swap("P0002", 5, null, "P0004", 5, null))
                .post("/api/plans/" + MONTH + "/swap").then().statusCode(409).body("code", equalTo("plan.solving"));
        given().post("/api/plans/" + MONTH + "/finalize").then().statusCode(409);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(plan())).post("/api/plans/" + MONTH
                + "/import").then().statusCode(409);
        // progress is persisted while solving (at most every 2 s)
        await().atMost(Duration.ofSeconds(10)).until(() -> "0hard/-10medium/-5soft".equals(plan().score()));
        given().get("/api/plans/" + MONTH).then().body("plan.status", equalTo("SOLVING"))
                .body("hardViolations", equalTo(1));

        given().post("/api/plans/" + MONTH + "/stop").then().statusCode(200);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        assertThat(plan().status()).isEqualTo(PlanStatus.STOPPED);
        assertThat(plan().assignments()).hasSize(6 * 31);
    }

    @Test
    void aStoppedPlanKeepsItsReasonUntilItIsPlannedAgain() throws Exception {
        String base = "/api/plans/" + MONTH;
        // an empty plan (the month may have one from another test) begun by hand; further edits keep the reason
        importPlan(new Plan(Plan.FORMAT, 1, MONTH, PlanStatus.EMPTY, null, 0, null, List.of()));
        assertThat(plan().status()).isEqualTo(PlanStatus.EMPTY);
        put("P0002", 5, null, false, true);
        assertThat(plan().status()).isEqualTo(PlanStatus.STOPPED);
        assertThat(plan().stopReason()).isEqualTo(StopReason.BY_HAND);
        put("P0002", 6, null, false, true);
        assertThat(plan().stopReason()).isEqualTo(StopReason.BY_HAND);
        // planned again: no reason, and none in the JSON
        given().post(base + "/solve").then().statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        assertThat(plan().status()).isEqualTo(PlanStatus.SOLVED);
        given().get(base).then().body("plan", not(hasKey("stopReason")));
        // stopped with "Stopp"; an edit keeps the reason, the export and its import too
        FakePlanningFacade.solveMillis = 60_000;
        given().post(base + "/solve").then().statusCode(202);
        given().post(base + "/stop").then().statusCode(200);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        assertThat(plan().stopReason()).isEqualTo(StopReason.STOP);
        put("P0002", 5, null, false, false);
        assertThat(plan().status()).isEqualTo(PlanStatus.STOPPED);
        assertThat(plan().stopReason()).isEqualTo(StopReason.STOP);
        byte[] json = given().get(base + "/export?format=json").then().statusCode(200).extract().asByteArray();
        assertThat(new String(json, java.nio.charset.StandardCharsets.UTF_8)).contains("\"stopReason\" : \"STOP\"");
        put("P0002", 5, null, false, true);
        given().contentType(ContentType.JSON).body(json).post(base + "/import").then().statusCode(200);
        assertThat(plan().stopReason()).isEqualTo(StopReason.STOP);
        // a plan file: a status it cannot keep becomes STOPPED for the import, a reason without STOPPED is dropped,
        // and a STOPPED plan of a file without the field (older exports) has none
        Plan current = plan();
        importPlan(new Plan(Plan.FORMAT, 1, MONTH, PlanStatus.SOLVING, null, 3, null, current.assignments()));
        assertThat(plan().status()).isEqualTo(PlanStatus.STOPPED);
        assertThat(plan().stopReason()).isEqualTo(StopReason.PLAN_IMPORT);
        String older = mapper.writeValueAsString(new Plan(Plan.FORMAT, 1, MONTH, PlanStatus.STOPPED, null, 3, null,
                current.assignments()));
        assertThat(older).doesNotContain("stopReason");
        given().contentType(ContentType.JSON).body(older).post(base + "/import").then().statusCode(200);
        assertThat(plan().status()).isEqualTo(PlanStatus.STOPPED);
        assertThat(plan().stopReason()).isNull();
        Map<String, Object> solvedWithReason = mapper.convertValue(new Plan(Plan.FORMAT, 1, MONTH, PlanStatus.SOLVED,
                null, 3, null, current.assignments()), new com.fasterxml.jackson.core.type.TypeReference<>() { });
        solvedWithReason.put("stopReason", "RESTART");
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(solvedWithReason)).post(base + "/import")
                .then().statusCode(200);
        assertThat(plan().status()).isEqualTo(PlanStatus.SOLVED);
        assertThat(plan().stopReason()).isNull();
        // an unknown reason is refused like an unknown status
        solvedWithReason.put("stopReason", "LATER");
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(solvedWithReason)).post(base + "/import")
                .then().statusCode(400);
        // a run cut off by a restart
        store.savePlan(new Plan(Plan.FORMAT, 1, MONTH, PlanStatus.SOLVING, null, 3, null, current.assignments()), 0, 0);
        plans.resetInterrupted(null);
        assertThat(plan().status()).isEqualTo(PlanStatus.STOPPED);
        assertThat(plan().stopReason()).isEqualTo(StopReason.RESTART);
    }

    void importPlan(Plan p) throws Exception {
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(p)).post("/api/plans/" + MONTH + "/import")
                .then().statusCode(200);
    }

    /** Sets a cell as sent (no check of what it was before). */
    void put(String personId, int day, String shiftId, boolean compRest, boolean pinned) throws Exception {
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment(personId, MONTH.atDay(day), shiftId, compRest, pinned)))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
    }

    /** A swap body; {@code expected} null leaves it out, else the shift the sender saw in a pinned cell ("-": free). */
    String swap(String a, int dayA, String expectedA, String b, int dayB, String expectedB) {
        return "{\"a\":" + swapCell(a, dayA, expectedA) + ",\"b\":" + swapCell(b, dayB, expectedB) + "}";
    }

    private String swapCell(String personId, int day, String expected) {
        String seen = expected == null ? ""
                : ",\"expected\":{\"shiftId\":" + ("-".equals(expected) ? "null" : "\"" + expected + "\"")
                        + ",\"compRest\":false,\"pinned\":true}";
        return "{\"personId\":\"" + personId + "\",\"date\":\"" + MONTH.atDay(day) + "\"" + seen + "}";
    }

    @Test
    void twoPeopleSwapDutiesInOneStepAndOneUndoTakesItBack() throws Exception {
        String path = "/api/plans/" + MONTH + "/swap";
        // same day: the duty goes to the other person, the free day comes back; both cells pinned
        put("P0002", 10, "DR-N", false, true);
        put("P0004", 10, null, false, true);
        given().contentType(ContentType.JSON).body(swap("P0002", 10, "-", "P0004", 10, "-")).post(path).then()
                .statusCode(409).body("code", equalTo("plan.cellConflict"));
        assertThat(plan().assignments()).contains(new PlanAssignment("P0002", MONTH.atDay(10), "DR-N", false, true));
        String result = given().contentType(ContentType.JSON).body(swap("P0002", 10, "DR-N", "P0004", 10, "-"))
                .post(path).then().statusCode(200).body("after.size()", equalTo(2)).extract().asString();
        assertThat(plan().assignments()).contains(new PlanAssignment("P0002", MONTH.atDay(10), null, false, true),
                new PlanAssignment("P0004", MONTH.atDay(10), "DR-N", false, true));
        // one undo with what the swap answered; a second one finds the cells changed and changes nothing
        var json = mapper.readTree(result);
        String undo = "{\"before\":" + json.get("before") + ",\"after\":" + json.get("after") + "}";
        given().contentType(ContentType.JSON).body(undo).post(path + "/undo").then().statusCode(200);
        assertThat(plan().assignments()).contains(new PlanAssignment("P0002", MONTH.atDay(10), "DR-N", false, true),
                new PlanAssignment("P0004", MONTH.atDay(10), null, false, true));
        given().contentType(ContentType.JSON).body(undo).post(path + "/undo").then().statusCode(409)
                .body("code", equalTo("plan.cellConflict"));
        given().contentType(ContentType.JSON).body("{\"before\":[],\"after\":[]}").post(path + "/undo").then()
                .statusCode(400).body("code", equalTo("swap.undoInvalid"));

        // two days, both with a duty: each takes the other's duty and is free on the own day
        put("P0002", 11, "DR-T", false, false);
        put("P0002", 12, null, false, false);
        put("P0004", 11, null, false, false);
        put("P0004", 12, "DR-N", false, false);
        // someone else fixed the free day the other duty goes to: refused when the sender says what it saw there
        String freeSeen = "\"expectedOther\":{\"shiftId\":null,\"compRest\":false,\"pinned\":false}";
        put("P0002", 12, null, false, true);
        given().contentType(ContentType.JSON).body(swap("P0002", 11, null, "P0004", 12, null)
                .replaceFirst("\\}", "," + freeSeen + "}")).post(path).then().statusCode(409)
                .body("code", equalTo("plan.cellConflict")).body("params.date", equalTo(MONTH.atDay(12).toString()));
        put("P0002", 12, null, false, false);
        given().contentType(ContentType.JSON).body(swap("P0002", 11, null, "P0004", 12, null)
                .replaceFirst("\\}", "," + freeSeen + "}")).post(path).then()
                .statusCode(200).body("after.size()", equalTo(4)).body("before.size()", equalTo(4));
        assertThat(plan().assignments()).contains(new PlanAssignment("P0002", MONTH.atDay(11), null, false, true),
                new PlanAssignment("P0002", MONTH.atDay(12), "DR-N", false, true),
                new PlanAssignment("P0004", MONTH.atDay(11), "DR-T", false, true),
                new PlanAssignment("P0004", MONTH.atDay(12), null, false, true));
        given().contentType(ContentType.JSON).body(swap("P0002", 11, null, "P0004", 12, null)).post(path).then()
                .statusCode(400).body("code", equalTo("swap.twoDays"));

        // refused, nothing changes: not free on the other day, an area not the person's, absent, fixed under
        // Eingaben, compensatory rest, the same person, nothing to swap
        put("P0006", 14, "AN-T", false, false);
        put("P0006", 15, "DR-T", false, false);
        put("P0002", 15, "AN-T", false, false);
        put("P0002", 14, null, false, false);
        put("P0001", 16, null, false, false);
        put("P0002", 16, "DR-N", false, false);
        put("P0003", 3, "AN-T", false, false);
        put("P0001", 3, null, false, false);
        put("P0003", 1, "AN-T", false, true);
        put("P0005", 1, null, false, false);
        put("P0005", 20, null, true, true);
        put("P0003", 20, "AN-T", false, false);
        put("P0001", 22, null, false, false);
        put("P0003", 22, null, false, false);
        List<PlanAssignment> before = plan().assignments();
        given().contentType(ContentType.JSON).body(swap("P0006", 14, null, "P0002", 15, null)).post(path).then()
                .statusCode(409).body("code", equalTo("swap.notFree")).body("params.personId", equalTo("P0006"));
        given().contentType(ContentType.JSON).body(swap("P0001", 16, null, "P0002", 16, null)).post(path).then()
                .statusCode(409).body("code", equalTo("swap.area"));
        given().contentType(ContentType.JSON).body(swap("P0003", 3, null, "P0001", 3, null)).post(path).then()
                .statusCode(409).body("code", equalTo("swap.absent")).body("params.personId", equalTo("P0001"));
        given().contentType(ContentType.JSON).body(swap("P0003", 1, null, "P0005", 1, null)).post(path).then()
                .statusCode(409).body("code", equalTo("swap.fixed"));
        given().contentType(ContentType.JSON).body(swap("P0003", 20, null, "P0005", 20, null)).post(path).then()
                .statusCode(409).body("code", equalTo("swap.compRest"));
        given().contentType(ContentType.JSON).body(swap("P0003", 20, null, "P0003", 21, null)).post(path).then()
                .statusCode(400).body("code", equalTo("swap.samePerson"));
        given().contentType(ContentType.JSON).body(swap("P0001", 22, null, "P0003", 22, null)).post(path).then()
                .statusCode(400).body("code", equalTo("swap.nothing"));
        given().contentType(ContentType.JSON).body(swap("P0001", 22, null, "P0003", 22, null).replace(
                MONTH.atDay(22).toString(), MONTH.plusMonths(1).atDay(1).toString())).post(path).then()
                .statusCode(400).body("code", equalTo("cell.outsideMonth"));
        assertThat(plan().assignments()).isEqualTo(before);

        // the preview: hours of both people before and after, nothing stored
        put("P0002", 18, "AN-T", false, false);
        put("P0004", 18, null, false, false);
        List<PlanAssignment> unchanged = plan().assignments();
        var preview = given().contentType(ContentType.JSON).body(swap("P0002", 18, "-", "P0004", 18, "-"))
                .post(path + "/preview").then().statusCode(409).body("code", equalTo("plan.cellConflict"));
        preview = given().contentType(ContentType.JSON).body(swap("P0002", 18, null, "P0004", 18, null))
                .post(path + "/preview").then().statusCode(200).body("people.personId", equalTo(List.of("P0002", "P0004")))
                .body("after.size()", equalTo(2));
        var people = preview.extract().jsonPath();
        assertThat(people.getDouble("people[0].after.plannedHours"))
                .isEqualTo(people.getDouble("people[0].before.plannedHours") - 12);
        assertThat(people.getDouble("people[1].after.plannedHours"))
                .isEqualTo(people.getDouble("people[1].before.plannedHours") + 12);
        assertThat(plan().assignments()).isEqualTo(unchanged);
        // the pins of this test would stay through the solves of the other tests
        given().header("If-Match", planVersion()).post("/api/plans/" + MONTH + "/unpin").then().statusCode(200);
    }

    @Test
    void failureMarksPlanFailed() {
        FakePlanningFacade.fail = true;
        // the start plan counted on the inputs of the run; the run reports another count for its own, unsaved plan
        FakePlanningFacade.analysisHardViolations = 7;
        try {
            given().post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
            await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
            // the plan kept is the start plan, and so is its count
            given().get("/api/plans/" + MONTH).then().body("plan.status", equalTo("FAILED"))
                    .body("stale", equalTo(false)).body("hardViolations", equalTo(7));
        } finally {
            FakePlanningFacade.analysisHardViolations = 0;
        }
    }

    @Test
    void invalidCellsAreRejected() throws Exception {
        for (PlanAssignment bad : List.of(new PlanAssignment("P9999", MONTH.atDay(1), null, false, true),
                new PlanAssignment("P0001", LocalDate.of(2031, 4, 1), null, false, true),
                new PlanAssignment("P0001", MONTH.atDay(1), "XX", false, true),
                new PlanAssignment("P0001", MONTH.atDay(1), "DR-T", true, true))) {
            given().contentType(ContentType.JSON).body(mapper.writeValueAsString(bad))
                    .put("/api/plans/" + MONTH + "/cells").then().statusCode(400);
        }
        given().get("/api/plans/2031-13").then().statusCode(400);
    }

    @Test
    void monthsPeriodsRulesConstraints() throws Exception {
        given().get("/api/months").then().statusCode(200)
                .body("find { it.month == '" + MONTH + "' }.hasPeriod", equalTo(true));
        given().get("/api/periods/" + MONTH).then().statusCode(200).body("absences[0].typeCode", equalTo("U"));
        given().get("/api/periods/2040-01").then().statusCode(200).body("month", equalTo("2040-01"))
                .body("absences.size()", equalTo(0));
        String invalid = "{\"month\":null,\"absences\":[{\"personId\":\"P0004\",\"date\":\"2031-03-10\","
                + "\"typeCode\":\"U\"},{\"personId\":\"P9999\",\"date\":\"2031-03-10\",\"typeCode\":\"U\"}],"
                + "\"wishes\":[],\"fixed\":[],\"previousDuties\":[]}";
        long revision = revision();
        // unknown people are rejected, not dropped
        given().contentType(ContentType.JSON).header("If-Match", revision).body(invalid).put("/api/periods/" + MONTH)
                .then().statusCode(400).body("code", equalTo("period.invalid"))
                .body("errors.code", hasItem("import.unknownPerson"));
        String period = "{\"month\":null,\"absences\":[{\"personId\":\"P0004\",\"date\":\"2031-03-10\","
                + "\"typeCode\":\"U\"}],\"wishes\":[],\"fixed\":[],\"previousDuties\":[],\"revision\":" + revision
                + "}";
        given().contentType(ContentType.JSON).body(period).put("/api/periods/" + MONTH).then().statusCode(200)
                .body("month", equalTo(MONTH.toString())).body("absences.size()", equalTo(1))
                .body("revision", equalTo((int) revision + 1));
        // a save based on an old revision is a conflict, a save without a revision is refused
        given().contentType(ContentType.JSON).header("If-Match", revision).body(period.replace(",\"revision\":"
                + revision, "")).put("/api/periods/" + MONTH).then().statusCode(409)
                .body("code", equalTo("period.conflict"));
        given().contentType(ContentType.JSON).body(period.replace(",\"revision\":" + revision, ""))
                .put("/api/periods/" + MONTH).then().statusCode(428).body("code", equalTo("period.revisionMissing"));

        given().get("/api/rules").then().statusCode(200).body("minDailyRestHours", equalTo(11.0f))
                .body("nightStart", equalTo("22:00"));
        String rules = given().get("/api/rules").then().extract().asString()
                .replace("\"weights\":{}", "\"weights\":{\"wishes\":77,\"rest\":5,\"onRequest\":3}");
        putRules(rules).statusCode(200);
        // Saved weights of constraints that are not tunable (any more, like onRequest) still load and are ignored.
        given().get("/api/rules").then().statusCode(200).body("weights.onRequest", equalTo(3));
        given().get("/api/constraints").then().statusCode(200)
                .body("find { it.id == 'wishes' }.weight", equalTo(77))
                .body("find { it.id == 'wishes' }.tunable", equalTo(true))
                .body("find { it.id == 'rest' }.weight", equalTo(1))
                .body("find { it.id == 'rest' }.tunable", equalTo(false));
        putRules(rules.replace("\"weights\":{\"wishes\":77,\"rest\":5,\"onRequest\":3}", "\"weights\":{}"))
                .statusCode(200);
        // The night distribution is stored with the rules; rules saved without it (older versions) load unchanged.
        String plain = given().get("/api/rules").then().body("nightDistribution", equalTo("HABIT")).extract().asString();
        putRules(plain.replace("\"HABIT\"", "\"EVEN\""))
                .statusCode(200);
        given().get("/api/rules").then().body("nightDistribution", equalTo("EVEN"));
        putRules(plain.replace("\"HABIT\"", "\"OFTEN\""))
                .statusCode(400);
        putRules(plain.replace(",\"nightDistribution\":\"HABIT\"", "")).statusCode(200);
        given().get("/api/rules").then().body("nightDistribution", org.hamcrest.Matchers.nullValue())
                .body("minDailyRestHours", equalTo(11.0f));
        putRules(plain).statusCode(200);

        String person =given().get("/api/dataset").then().statusCode(200).body("periods.size()", equalTo(0))
                .extract().jsonPath().prettify();
        String p1 = mapper.writeValueAsString(mapper.readTree(person).path("people").get(0));
        String read = mapper.readTree(person).path("revision").asText();
        given().contentType(ContentType.JSON).header("If-Match", read)
                .body(p1.replace("\"weeklyHours\":40.0", "\"weeklyHours\":30.0"))
                .put("/api/dataset/people/P0001").then().statusCode(200).body("item.weeklyHours", equalTo(30.0f));
        given().get("/api/dataset").then().body("people[0].weeklyHours", equalTo(30.0f));
        given().contentType(ContentType.JSON).header("If-Match", Long.parseLong(read) + 1).body(p1)
                .put("/api/dataset/people/P0002").then().statusCode(400);
    }
}
