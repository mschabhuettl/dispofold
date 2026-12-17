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

    @Inject
    javax.sql.DataSource dataSource;

    @BeforeEach
    void planned() throws Exception {
        FakePlanningFacade.solveMillis = 100;
        FakePlanningFacade.fail = false;
        FakePlanningFacade.failAnalysis = false;
        FakePlanningFacade.analysisHardViolations = 0;
        FakePlanningFacade.finalHardViolations = 0;
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(TestData.withVacationProtectingTheWholeDay(TestData.dataset(MONTH))))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
    }

    @AfterEach
    void waitForSolver() {
        FakePlanningFacade.failAnalysis = false;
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
                "fixed", change.getList("fixed"), "cells", change.getList("cells"), "planHash",
                change.getString("planHash")));
    }

    boolean stale() {
        return given().get("/api/plans/" + MONTH).then().extract().<Boolean> path("stale");
    }

    /** Saves the period as given (a page's PUT) and returns the answer. */
    JsonPath putPeriod(Map<String, Object> period) throws Exception {
        return given().contentType(ContentType.JSON).body(mapper.writeValueAsString(period))
                .put("/api/periods/" + MONTH).then().statusCode(200).extract().jsonPath();
    }

    /** The period of a PUT answer, as the page keeps it (without the plan cells it replaced and the plan's hash). */
    Map<String, Object> periodOf(JsonPath answer) {
        Map<String, Object> period = new java.util.HashMap<>(answer.getMap("$"));
        period.remove("replacedCells");
        period.remove("planHash");
        return period;
    }

    Map<String, Object> storedPeriod() {
        return new java.util.HashMap<>(given().get("/api/periods/" + MONTH).then().statusCode(200).extract()
                .jsonPath().getMap("$"));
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
                "fixed", List.of(), "cells", change.getList("cells"), "planHash", change.getString("planHash")));
        given().contentType(ContentType.JSON).body(gone).post("/api/plans/" + MONTH + "/absence/undo").then()
                .statusCode(409).body("code", equalTo("absence.undoGone"));
        assertThat(plan().assignments()).isEqualTo(after.assignments());
        assertThat(revision()).isEqualTo(change.getLong("revision"));
    }

    @Test
    void anUndoAfterSomebodyElseTookTheGapIsRefused() throws Exception {
        LocalDate day = MONTH.atDay(13);
        JsonPath change = given().contentType(ContentType.JSON).body(absence("P0002", day, day, revision(), false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(200).extract().jsonPath();
        // another person is set on the day of the freed duty: the undo would staff it twice
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0006", day, "AN-T", false, true)))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        Plan now = plan();
        given().contentType(ContentType.JSON).body(undo("P0002", day, day, change))
                .post("/api/plans/" + MONTH + "/absence/undo").then().statusCode(409)
                .body("code", equalTo("absence.undoGone"));
        assertThat(plan().assignments()).isEqualTo(now.assignments());
        assertThat(revision()).isEqualTo(change.getLong("revision"));
    }

    @Test
    void aSickNoteOrItsUndoWhoseAnalysisFailsStoresNothing() throws Exception {
        LocalDate day = MONTH.atDay(15);
        long rev = revision();
        Plan before = plan();
        FakePlanningFacade.failAnalysis = true;
        given().contentType(ContentType.JSON).body(absence("P0002", day, day, rev, false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(500);
        FakePlanningFacade.failAnalysis = false;
        assertThat(revision()).isEqualTo(rev);
        assertThat(given().get("/api/periods/" + MONTH).then().extract().jsonPath()
                .getList("absences.findAll { it.personId == 'P0002' }")).isEmpty();
        assertThat(plan().assignments()).isEqualTo(before.assignments());

        JsonPath change = given().contentType(ContentType.JSON).body(absence("P0002", day, day, rev, false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(200).extract().jsonPath();
        Plan after = plan();
        FakePlanningFacade.failAnalysis = true;
        given().contentType(ContentType.JSON).body(undo("P0002", day, day, change))
                .post("/api/plans/" + MONTH + "/absence/undo").then().statusCode(500);
        FakePlanningFacade.failAnalysis = false;
        assertThat(revision()).isEqualTo(change.getLong("revision"));
        assertThat(plan().assignments()).isEqualTo(after.assignments());
        // nothing was half done: the undo still works
        given().contentType(ContentType.JSON).body(undo("P0002", day, day, change))
                .post("/api/plans/" + MONTH + "/absence/undo").then().statusCode(200);
        assertThat(plan().assignments()).isEqualTo(before.assignments());
    }

    /**
     * A database error on the plan write, after the period was written: period and plan are one transaction, so a
     * sick note or a period PUT stores neither (no half save).
     */
    @Test
    void aPlanWriteThatFailsStoresNoPeriodEither() throws Exception {
        LocalDate day = MONTH.atDay(15);
        long rev = revision();
        Map<String, Object> period = storedPeriod();
        Plan before = plan();
        Map<String, Object> withFixed = new java.util.HashMap<>(period);
        List<Object> fixed = new java.util.ArrayList<>((List<?>) period.get("fixed"));
        fixed.add(Map.of("personId", "P0002", "date", day.toString(), "shiftId", "DR-N"));
        withFixed.put("fixed", fixed);
        // the plan write (and only it) fails: the analysis reports hard violations the table does not accept
        FakePlanningFacade.analysisHardViolations = 4242;
        sql("alter table plan add constraint plan_write_fails check (hard_violations <> 4242)");
        try {
            given().contentType(ContentType.JSON).body(absence("P0002", day, day, rev, false))
                    .post("/api/plans/" + MONTH + "/absence").then().statusCode(500);
            given().contentType(ContentType.JSON).body(mapper.writeValueAsString(withFixed))
                    .put("/api/periods/" + MONTH).then().statusCode(500);
        } finally {
            FakePlanningFacade.analysisHardViolations = 0;
            sql("alter table plan drop constraint plan_write_fails");
        }
        assertThat(revision()).isEqualTo(rev);
        assertThat(storedPeriod()).isEqualTo(period);
        assertThat(plan().assignments()).isEqualTo(before.assignments());
        // nothing was half done: the same change saves now
        given().contentType(ContentType.JSON).body(absence("P0002", day, day, rev, false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(200);
        assertThat(cell("P0002", day)).isNotEqualTo(before.assignments().stream()
                .filter(a -> a.personId().equals("P0002") && a.date().equals(day)).findFirst().orElseThrow());
    }

    private void sql(String statement) throws Exception {
        try (java.sql.Connection c = dataSource.getConnection(); java.sql.Statement s = c.createStatement()) {
            s.execute(statement);
        }
    }

    @Test
    void malformedUndoListsAreRefused() throws Exception {
        LocalDate day = MONTH.atDay(17);
        JsonPath change = given().contentType(ContentType.JSON).body(absence("P0002", day, day, revision(), false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(200).extract().jsonPath();
        Plan after = plan();
        Map<String, Object> cell = Map.of("personId", "P0002", "date", day.toString(), "shiftId", "AN-T",
                "compRest", false, "pinned", false);
        Map<String, Object> restWithDuty = Map.of("personId", "P0002", "date", day.toString(), "shiftId", "AN-T",
                "compRest", true, "pinned", false);
        Map<String, Object> noPerson = Map.of("date", day.toString());
        Map<String, List<Object>> refused = Map.of(
                "cell.compRestWithShift", List.<Object>of("cells", List.of(restWithDuty)),
                "absence.undoInvalid", List.<Object>of("cells", List.of(cell, cell)),
                "import.badReplacedHours", List.<Object>of("absences",
                        List.of(Map.of("personId", "P0002", "date", day.toString(), "typeCode", "U",
                                "replacedHours", 30))));
        for (Map.Entry<String, List<Object>> e : refused.entrySet()) {
            Map<String, Object> body = new java.util.HashMap<>(mapper.readValue(undo("P0002", day, day, change),
                    Map.class));
            body.put((String) e.getValue().get(0), e.getValue().get(1));
            given().contentType(ContentType.JSON).body(mapper.writeValueAsString(body))
                    .post("/api/plans/" + MONTH + "/absence/undo").then().statusCode(400)
                    .body("code", equalTo(e.getKey()));
        }
        for (String list : List.of("cells", "absences", "fixed")) {
            Map<String, Object> body = new java.util.HashMap<>(mapper.readValue(undo("P0002", day, day, change),
                    Map.class));
            body.put(list, List.of(noPerson));
            given().contentType(ContentType.JSON).body(mapper.writeValueAsString(body))
                    .post("/api/plans/" + MONTH + "/absence/undo").then().statusCode(400)
                    .body("code", equalTo("absence.undoInvalid"));
        }
        Map<String, Object> noHash = new java.util.HashMap<>(mapper.readValue(undo("P0002", day, day, change),
                Map.class));
        noHash.remove("planHash");
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(noHash))
                .post("/api/plans/" + MONTH + "/absence/undo").then().statusCode(400)
                .body("code", equalTo("absence.undoInvalid"));
        assertThat(plan().assignments()).isEqualTo(after.assignments());
        assertThat(revision()).isEqualTo(change.getLong("revision"));
    }

    @Test
    void twoAbsencesOfADayAcceptedBeforeComeBackWithTheUndo() throws Exception {
        LocalDate day = MONTH.atDay(25);
        Map<String, Object> period = storedPeriod();
        List<Object> absences = new java.util.ArrayList<>((List<?>) period.get("absences"));
        absences.add(Map.of("personId", "P0004", "date", day.toString(), "typeCode", "U"));
        absences.add(Map.of("personId", "P0004", "date", day.toString(), "typeCode", "ER"));
        period.put("absences", absences);
        putPeriod(period);
        JsonPath change = given().contentType(ContentType.JSON).body(absence("P0004", day, day, revision(), false))
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(200).extract().jsonPath();
        assertThat(change.getList("absences")).hasSize(2);
        given().contentType(ContentType.JSON).body(undo("P0004", day, day, change))
                .post("/api/plans/" + MONTH + "/absence/undo").then().statusCode(200);
        assertThat(given().get("/api/periods/" + MONTH).then().extract().jsonPath()
                .getList("absences.findAll { it.personId == 'P0004' }.typeCode")).containsExactly("U", "ER");
    }

    @Test
    void theReplacedHoursOfANightOverTheClockChangeAreItsRealHours() throws Exception {
        // 19:00 on 30 October to 07:00 on 31 October 2027 in Vienna lasts 13 real hours: the clock goes back
        YearMonth october = YearMonth.of(2027, 10);
        LocalDate day = october.atDay(30);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(october)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new app.dispofold.model.PlanAssignment("P0002", day, "DR-N", false,
                        true)))
                .put("/api/plans/" + october + "/cells").then().statusCode(200);
        Map<String, Object> period = new java.util.HashMap<>(given().get("/api/periods/" + october).then()
                .statusCode(200).extract().jsonPath().getMap("$"));
        List<Object> absences = new java.util.ArrayList<>((List<?>) period.get("absences"));
        absences.add(Map.of("personId", "P0002", "date", day.toString(), "typeCode", "U"));
        period.put("absences", absences);
        JsonPath saved = given().contentType(ContentType.JSON).body(mapper.writeValueAsString(period))
                .put("/api/periods/" + october).then().statusCode(200).extract().jsonPath();
        assertThat(saved.getDouble("absences.find { it.personId == 'P0002' && it.date == '" + day
                + "' }.replacedHours")).isEqualTo(13.0);
    }

    @Test
    void theAnswerToAPeriodSaveIsTheStoredPeriod() throws Exception {
        LocalDate day = MONTH.atDay(15);
        Map<String, Object> period = storedPeriod();
        List<Object> absences = new java.util.ArrayList<>((List<?>) period.get("absences"));
        absences.add(Map.of("personId", "P0002", "date", day.toString(), "typeCode", "U"));
        period.put("absences", absences);
        JsonPath saved = putPeriod(period);
        // the hours of the duty the absence replaced, as stored
        assertThat(saved.getDouble("absences.find { it.personId == 'P0002' && it.date == '" + day
                + "' }.replacedHours")).isEqualTo(12.0);
        assertThat(saved.getLong("revision")).isEqualTo(revision());
    }

    @Test
    void theUndoOfAnAddedFixedDutyBringsBackTheCellItReplaced() throws Exception {
        LocalDate day = MONTH.atDay(20);
        PlanAssignment before = cell("P0002", day);
        assertThat(before).isEqualTo(new PlanAssignment("P0002", day, "AN-T", false, false));
        Map<String, Object> period = storedPeriod();
        List<Object> fixed = new java.util.ArrayList<>((List<?>) period.get("fixed"));
        fixed.add(Map.of("personId", "P0002", "date", day.toString(), "shiftId", "DR-N"));
        period.put("fixed", fixed);
        JsonPath saved = putPeriod(period);
        assertThat(cell("P0002", day)).isEqualTo(new PlanAssignment("P0002", day, "DR-N", false, true));
        assertThat(mapper.convertValue(saved.getList("replacedCells"), PlanAssignment[].class))
                .containsExactly(before);

        // the undo, as the Eingaben page sends it: the period without the Vorgabe, the replaced cells and the hash
        Map<String, Object> undone = periodOf(saved);
        undone.put("fixed", ((List<?>) period.get("fixed")).subList(0, fixed.size() - 1));
        undone.put("restoreCells", saved.getList("replacedCells"));
        undone.put("restoreHash", saved.getString("planHash"));
        putPeriod(undone);
        assertThat(cell("P0002", day)).isEqualTo(before);
    }

    @Test
    void theUndoOfAnAddedFixedDutyAfterThePlanChangedOnlyUnpins() throws Exception {
        LocalDate day = MONTH.atDay(22);
        Map<String, Object> period = storedPeriod();
        List<Object> fixed = new java.util.ArrayList<>((List<?>) period.get("fixed"));
        fixed.add(Map.of("personId", "P0002", "date", day.toString(), "shiftId", "DR-N"));
        period.put("fixed", fixed);
        JsonPath saved = putPeriod(period);
        // the plan changed since (here another cell; a solve as well): the cell it replaced may no longer fit
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0006", day, null, false, true)))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        Map<String, Object> undone = periodOf(saved);
        undone.put("revision", revision());
        undone.put("fixed", fixed.subList(0, fixed.size() - 1));
        undone.put("restoreCells", saved.getList("replacedCells"));
        undone.put("restoreHash", saved.getString("planHash"));
        putPeriod(undone);
        assertThat(cell("P0002", day)).isEqualTo(new PlanAssignment("P0002", day, "DR-N", false, false));
    }

    @Test
    void anAbsenceKnownBeforeThePlanningComesBackWithTheUndoAsItWas() throws Exception {
        Map<String, Object> period = storedPeriod();
        List<?> absences = (List<?>) period.get("absences");
        Map<?, ?> first = (Map<?, ?>) absences.stream().filter(a -> ((Map<?, ?>) a).get("replacedHours") == null)
                .findFirst().orElseThrow(() -> new AssertionError("the test data needs an absence from the import"));
        Map<String, Object> removed = new java.util.HashMap<>(period);
        removed.put("absences", absences.stream().filter(a -> a != first).toList());
        JsonPath afterRemove = putPeriod(removed);
        // the undo puts it back as it was sent: no replaced duty, not 0
        Map<String, Object> back = periodOf(afterRemove);
        List<Object> again = new java.util.ArrayList<>((List<?>) back.get("absences"));
        again.add(first);
        back.put("absences", again);
        back.put("undo", true);
        putPeriod(back);
        assertThat(((List<?>) storedPeriod().get("absences")).stream().map(a -> (Map<?, ?>) a)
                .filter(a -> a.get("personId").equals(first.get("personId")) && a.get("date").equals(first.get("date")))
                .findFirst().orElseThrow().get("replacedHours")).isNull();
        assertThat(stale()).isFalse();
        // without the mark the same absence counts as entered now
        Map<String, Object> current = storedPeriod();
        current.put("absences", ((List<?>) current.get("absences")).stream().map(x -> (Map<?, ?>) x)
                .filter(x -> !(x.get("personId").equals(first.get("personId")) && x.get("date").equals(first.get("date"))))
                .toList());
        Map<String, Object> entered = periodOf(putPeriod(current));
        List<Object> withIt = new java.util.ArrayList<>((List<?>) entered.get("absences"));
        withIt.add(first);
        entered.put("absences", withIt);
        putPeriod(entered);
        assertThat(((List<?>) storedPeriod().get("absences")).stream().map(a -> (Map<?, ?>) a)
                .filter(a -> a.get("personId").equals(first.get("personId")) && a.get("date").equals(first.get("date")))
                .findFirst().orElseThrow().get("replacedHours")).isNotNull();
    }

    @Test
    void entriesPutBackAtTheEndAndASickMarkLeaveThePlanCurrent() throws Exception {
        Map<String, Object> period = storedPeriod();
        List<Object> wishes = new java.util.ArrayList<>((List<?>) period.get("wishes"));
        wishes.add(Map.of("personId", "P0004", "date", MONTH.atDay(10).toString(), "kind", "OFF"));
        period.put("wishes", wishes);
        JsonPath saved = putPeriod(period);
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        assertThat(stale()).isFalse();

        // remove the first wish, then put it back as the undo does: at the end
        Map<String, Object> removed = periodOf(saved);
        List<?> stored = saved.getList("wishes");
        removed.put("wishes", stored.subList(1, stored.size()));
        JsonPath afterRemove = putPeriod(removed);
        assertThat(stale()).isTrue();
        Map<String, Object> back = periodOf(afterRemove);
        List<Object> reordered = new java.util.ArrayList<>(stored.subList(1, stored.size()));
        reordered.add(stored.get(0));
        back.put("wishes", reordered);
        putPeriod(back);
        assertThat(stale()).isFalse();

        // which type a sick note offers first changes no plan (the type keeps protecting the whole day: without it
        // the sick note's type would not, which changes plans)
        long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        String vacation = "{\"code\":\"U\",\"name\":\"Urlaub\",\"reducesTarget\":true,\"chargesAccount\":false,"
                + "\"compensatoryRest\":false,\"color\":\"#A3C585\",\"wholeDay\":true,\"sick\":true}";
        given().contentType(ContentType.JSON).header("If-Match", revision).body(vacation)
                .put("/api/dataset/absenceTypes/U").then().statusCode(200);
        given().get("/api/dataset").then().body("absenceTypes.find { it.code == 'U' }.sick", equalTo(true));
        assertThat(stale()).isFalse();
        given().contentType(ContentType.JSON)
                .header("If-Match", given().get("/api/dataset").then().extract().jsonPath().getLong("revision"))
                .body(vacation.replace("true}", "false}")).put("/api/dataset/absenceTypes/U").then().statusCode(200);
    }

    @Test
    void aFailedGapFillKeepsTheStartCells() throws Exception {
        // a free cell the fake solver would fill
        LocalDate day = MONTH.atDay(21);
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0002", day, null, false, false)))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        List<PlanAssignment> start = plan().assignments();
        // long enough for an unfinished plan to be saved (every two seconds), then it fails
        FakePlanningFacade.solveMillis = 2_600;
        FakePlanningFacade.fail = true;
        given().contentType(ContentType.JSON).body("{\"gapsOnly\": true}").post("/api/plans/" + MONTH + "/solve")
                .then().statusCode(202);
        await().atMost(Duration.ofSeconds(10)).until(() -> !solving());
        assertThat(plan().status()).isEqualTo(app.dispofold.model.PlanStatus.FAILED);
        assertThat(plan().assignments()).isEqualTo(start);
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
    void solveOptionsOutsideTheirRangeAreNamed() {
        String[][] cases = {
            {"{\"seed\": -1}", "seed"},
            {"{\"seed\": 9007199254740992}", "seed"},
            {"{\"timeLimitSeconds\": 86401}", "timeLimitSeconds"},
            {"{\"timeLimitSeconds\": 0}", "timeLimitSeconds"},
            {"{\"timeLimitSeconds\": 3000000000}", "timeLimitSeconds"},
            {"{\"moveLimit\": 0}", "moveLimit"},
        };
        for (String[] c : cases) {
            given().contentType(ContentType.JSON).body(c[0]).post("/api/plans/" + MONTH + "/solve").then()
                    .statusCode(400).body("code", equalTo("request.solveOptionRange"))
                    .body("params.option", equalTo(c[1]));
        }
        // a value of another kind is no range
        given().contentType(ContentType.JSON).body("{\"seed\": \"abc\"}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(400).body("code", equalTo("request.solveOptions"));
        given().contentType(ContentType.JSON).body("{\"timeLimitSeconds\": 86400}")
                .post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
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
