package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.model.Restriction;
import app.dispofold.model.RestrictionKind;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ValidatableResponse;

/**
 * A resting shift: closed months keep it for evaluation and export as if it did not rest, open months cannot plan it,
 * and an import lets a shift rest that it no longer has but a closed month uses. With the real solver.
 */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class RestingShiftTest {

    static final YearMonth MONTH = YearMonth.of(2072, 5);
    static final YearMonth NEXT = MONTH.plusMonths(1);

    @Inject
    ObjectMapper mapper;

    @Inject
    DataSource dataSource;

    @Inject
    PlanService plans;

    @Inject
    MasterDataService masterData;

    @BeforeEach
    void start() throws Exception {
        clean();
        imported(dataset(MONTH), "").statusCode(200);
    }

    @AfterEach
    void clean() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            for (String table : List.of("period", "plan", "history", "dataset")) {
                s.executeUpdate("delete from " + table);
            }
        }
    }

    // Helpers

    ObjectNode dataset(YearMonth month) {
        return mapper.valueToTree(TestData.withVacationProtectingTheWholeDay(TestData.dataset(month)));
    }

    /** The dataset without the shift. */
    static ObjectNode without(ObjectNode d, String shiftId) {
        ArrayNode shifts = (ArrayNode) d.path("shifts");
        for (int i = shifts.size() - 1; i >= 0; i--) {
            if (shifts.get(i).path("id").asText().equals(shiftId)) {
                shifts.remove(i);
            }
        }
        return d;
    }

    ValidatableResponse imported(JsonNode d, String query) {
        return given().contentType(ContentType.JSON).body(d.toString()).post("/api/import/dataset" + query).then();
    }

    JsonNode export() throws Exception {
        return mapper.readTree(given().get("/api/dataset/export").then().statusCode(200).extract().asString());
    }

    long revision() {
        return given().get("/api/dataset").then().statusCode(200).extract().jsonPath().getLong("revision");
    }

    ObjectNode shift(String id) throws Exception {
        for (JsonNode s : mapper.readTree(given().get("/api/dataset").asString()).path("shifts")) {
            if (s.path("id").asText().equals(id)) {
                return (ObjectNode) s;
            }
        }
        return null;
    }

    ValidatableResponse put(ObjectNode shift) {
        return given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision()))
                .body(shift.toString()).put("/api/dataset/shifts/" + shift.path("id").asText()).then();
    }

    void rest(String id, boolean resting) throws Exception {
        put(shift(id).put("resting", resting)).statusCode(200);
    }

    static ValidatableResponse cell(YearMonth month, String person, int day, String shift, boolean pinned) {
        Map<String, Object> cell = new HashMap<>();
        cell.put("personId", person);
        cell.put("date", month.atDay(day).toString());
        cell.put("shiftId", shift);
        cell.put("pinned", pinned);
        return given().contentType(ContentType.JSON).body(cell).put("/api/plans/" + month + "/cells").then();
    }

    static JsonPath state(YearMonth month) {
        return given().get("/api/plans/" + month).then().statusCode(200).extract().jsonPath();
    }

    static String shiftOf(YearMonth month, String person, int day) {
        return state(month).getString("plan.assignments.find { it.personId == '" + person + "' && it.date == '"
                + month.atDay(day) + "' }.shiftId");
    }

    static void close(YearMonth month) {
        given().post("/api/plans/" + month + "/finalize").then().statusCode(200);
    }

    static void solve(YearMonth month, String options) {
        given().contentType(ContentType.JSON).body(options).post("/api/plans/" + month + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(60)).until(() -> !state(month).getBoolean("solving"));
        assertThat(state(month).getString("plan.status")).isEqualTo("SOLVED");
    }

    /** Everything that evaluates or exports the month, by path; the time of the last export is no part of it. */
    static Map<String, String> evaluated(YearMonth month) {
        Map<String, String> all = new LinkedHashMap<>();
        for (String path : List.of("/analysis", "/problems", "/hits", "/coverage/AN", "/coverage/DR", "/shorter",
                "/people/P0002", "/people/P0004", "/export?format=csv", "/export?format=json", "")) {
            all.put(path, given().get("/api/plans/" + month + path).then().statusCode(200).extract().asString());
        }
        // the exports above note their own time
        all.computeIfPresent("", (k, state) -> state.replaceFirst("\"issued\":\"[^\"]*\"", ""));
        all.put("counts", given().get("/api/data/counts").then().statusCode(200).extract().asString());
        return all;
    }

    /** A closed month with duties on DR-N: an exception for it, a night before the month's end. */
    void closed(YearMonth month) {
        cell(month, "P0002", 5, "DR-N", true).statusCode(200);
        cell(month, "P0002", 6, "DR-N", false).statusCode(200);
        cell(month, "P0004", month.lengthOfMonth(), "DR-N", true).statusCode(200);
        cell(month, "P0006", 9, "DR-T", true).statusCode(200);
        close(month);
    }

    // The format

    @Test
    void onlyADatasetWithARestingShiftHasVersion3() throws Exception {
        assertThat(export().path("version").asInt()).isEqualTo(2);
        assertThat(export().toString()).doesNotContain("resting");
        rest("DR-N", true);
        JsonNode file = export();
        assertThat(file.path("version").asInt()).isEqualTo(3);
        assertThat(file.path("shifts").findValuesAsText("resting")).containsExactly("true");
        assertThat(file.path("shifts").get(2).path("resting").asBoolean()).isTrue();
        JsonNode anonymous = mapper.readTree(given().get("/api/data/anonymized?month=" + MONTH).then().statusCode(200)
                .extract().asString()).path("dataset");
        assertThat(anonymous.path("version").asInt()).isEqualTo(3);
        assertThat(anonymous.path("shifts").get(2).path("resting").asBoolean()).isTrue();
        // its own file comes back the same
        clean();
        imported(file, "").statusCode(200);
        assertThat(export()).isEqualTo(file);
        rest("DR-N", false);
        assertThat(export().path("version").asInt()).isEqualTo(2);
        assertThat(export().toString()).doesNotContain("resting");
    }

    @Test
    void version3WithoutARestingShiftIsTakenAndVersion5IsNot() throws Exception {
        clean();
        imported(dataset(MONTH).put("version", 5), "").statusCode(400)
                .body("errors[0].code", equalTo("import.version")).body("errors[0].params.version", equalTo(5));
        imported(dataset(MONTH).put("version", 3), "").statusCode(200);
        assertThat(export().path("version").asInt()).isEqualTo(2);
    }

    @Test
    void changesOfTheMasterDataAreStillCheckedWithARestingShift() throws Exception {
        rest("DR-N", true);
        put(shift("DR-T").put("areaId", "XX")).statusCode(400).body("code", equalTo("masterdata.invalid"))
                .body("errors.code", hasItem("import.unknownArea"));
        ObjectNode file = (ObjectNode) export();
        ((ObjectNode) file.path("shifts").get(1)).put("areaId", "XX");
        imported(file, "?replace=true").statusCode(400).body("errors.code", hasItem("import.unknownArea"));
    }

    // Closed months

    @Test
    void aClosedMonthIsEvaluatedAndExportedAsIfTheShiftDidNotRest() throws Exception {
        closed(MONTH);
        Map<String, String> before = evaluated(MONTH);
        assertThat(before.get("/export?format=csv")).contains("DR-N");
        rest("DR-N", true);
        assertThat(evaluated(MONTH)).isEqualTo(before);
        rest("DR-T", true);
        assertThat(evaluated(MONTH)).isEqualTo(before);
    }

    @Test
    void aMonthClosedWithARestingShiftHasTheNumbersOfOneClosedWithout() throws Exception {
        List<Object> entries = new ArrayList<>();
        List<Map<String, String>> closed = new ArrayList<>();
        for (boolean resting : List.of(false, true)) {
            clean();
            imported(dataset(MONTH), "").statusCode(200);
            cell(MONTH, "P0002", 5, "DR-N", true).statusCode(200);
            cell(MONTH, "P0002", 6, "DR-N", false).statusCode(200);
            if (resting) {
                rest("DR-N", true);
            }
            entries.add(given().post("/api/plans/" + MONTH + "/finalize").then().statusCode(200).extract().jsonPath()
                    .getList(""));
            Map<String, String> all = evaluated(MONTH);
            // both hold the time of the last write
            all.remove("");
            all.remove("/export?format=json");
            closed.add(all);
        }
        assertThat(entries.get(1)).isEqualTo(entries.get(0));
        assertThat(closed.get(1)).isEqualTo(closed.get(0));
    }

    @Test
    void aRareShiftOfAClosedMonthIsJudgedAsIfTheUsualOneDidNotRest() throws Exception {
        // DR-M was almost never worked and lies inside DR-T: on request only as long as DR-T counts
        clean();
        ObjectNode d = dataset(MONTH);
        ObjectNode rare = ((ObjectNode) d.path("shifts").get(1)).deepCopy();
        ((ArrayNode) d.path("shifts")).add(rare.put("id", "DR-M").put("code", "RM").put("start", "09:00")
                .put("end", "17:00").put("usage", 0.0));
        imported(d, "").statusCode(200);
        cell(MONTH, "P0002", 5, "DR-M", false).statusCode(200);
        Object usual = given().get("/api/plans/" + MONTH + "/analysis").jsonPath().get("constraints");
        rest("DR-T", true);
        assertThat(given().get("/api/plans/" + MONTH + "/analysis").jsonPath().<Object> get("constraints"))
                .isNotEqualTo(usual);
        solve(MONTH, "{\"moveLimit\":1000}");
        close(MONTH);
        Map<String, String> closed = evaluated(MONTH);
        JsonPath analysis = given().get("/api/plans/" + MONTH + "/analysis").jsonPath();
        assertThat(state(MONTH).getString("plan.score")).isEqualTo(analysis.getString("score"));
        assertThat(state(MONTH).getInt("hardViolations")).isEqualTo(analysis.getInt("hardViolations"));
        rest("DR-T", false);
        assertThat(evaluated(MONTH)).isEqualTo(closed);
    }

    @Test
    void theCountOfAMonthPlannedWithARestingShiftStaysWhenItIsClosed() throws Exception {
        rest("DR-N", true);
        solve(MONTH, "{\"moveLimit\":1000}");
        int count = state(MONTH).getInt("hardViolations");
        close(MONTH);
        assertThat(state(MONTH).getInt("hardViolations")).isEqualTo(count);
    }

    // Open months

    @Test
    void anOpenMonthTakesNoRestingShiftByHand() throws Exception {
        cell(MONTH, "P0002", 5, "DR-N", false).statusCode(200);
        rest("DR-N", true);
        cell(MONTH, "P0004", 5, "DR-N", true).statusCode(409).body("code", equalTo("cell.restingShift"))
                .body("params.shiftId", equalTo("DR-N"));
        cell(MONTH, "P0002", 6, "DR-N", true).statusCode(409).body("code", equalTo("cell.restingShift"));
        // the duty that was there stays and can be pinned and released
        cell(MONTH, "P0002", 5, "DR-N", true).statusCode(200);
        cell(MONTH, "P0002", 5, "DR-N", false).statusCode(200);
        assertThat(state(MONTH).getList("restingDuties.date")).containsExactly(MONTH.atDay(5).toString());
        assertThat(state(MONTH).getList("restingDuties.shiftId")).containsExactly("DR-N");
        cell(MONTH, "P0002", 5, null, false).statusCode(200);
        cell(MONTH, "P0002", 5, "DR-N", true).statusCode(409);
        assertThat(state(MONTH).getList("restingDuties")).isEmpty();
        // awake it can be planned again
        rest("DR-N", false);
        cell(MONTH, "P0004", 5, "DR-N", true).statusCode(200);
        assertThat(state(MONTH).getList("restingDuties")).isEmpty();
    }

    @Test
    void aDutyOnARestingShiftIsNotSwapped() throws Exception {
        cell(MONTH, "P0002", 5, "DR-N", false).statusCode(200);
        cell(MONTH, "P0004", 5, "DR-T", false).statusCode(200);
        String swap = "{\"a\":{\"personId\":\"P0002\",\"date\":\"" + MONTH.atDay(5) + "\"},\"b\":{\"personId\":\"P0004\","
                + "\"date\":\"" + MONTH.atDay(5) + "\"}}";
        String done = given().contentType(ContentType.JSON).body(swap).post("/api/plans/" + MONTH + "/swap").then()
                .statusCode(200).extract().asString();
        rest("DR-N", true);
        for (String path : List.of("/swap", "/swap/preview")) {
            given().contentType(ContentType.JSON).body(swap).post("/api/plans/" + MONTH + path).then().statusCode(409)
                    .body("code", equalTo("cell.restingShift"));
        }
        // the undo moves the duty back, it plans no new one
        JsonNode result = mapper.readTree(done);
        ObjectNode undo = mapper.createObjectNode();
        undo.set("before", result.path("before"));
        undo.set("after", result.path("after"));
        given().contentType(ContentType.JSON).body(undo.toString()).post("/api/plans/" + MONTH + "/swap/undo").then()
                .statusCode(200);
        assertThat(shiftOf(MONTH, "P0002", 5)).isEqualTo("DR-N");
        // but an undo that would bring one the plan does not have is refused
        String made = undo.toString().replace("DR-T", "DR-N");
        ObjectNode planted = (ObjectNode) mapper.readTree(made);
        cell(MONTH, "P0002", 5, null, false).statusCode(200);
        cell(MONTH, "P0004", 5, null, false).statusCode(200);
        for (JsonNode a : planted.path("after")) {
            ((ObjectNode) a).putNull("shiftId").put("pinned", false);
        }
        given().contentType(ContentType.JSON).body(planted.toString()).post("/api/plans/" + MONTH + "/swap/undo")
                .then().statusCode(409).body("code", equalTo("cell.restingShift"));
    }

    /** Takes back an absence with the lists of the answer to it, {@code cells} and {@code fixed} replaced if given. */
    ValidatableResponse undoAbsence(JsonNode entered, String person, int day, JsonNode cells, JsonNode fixed) {
        ObjectNode undo = mapper.createObjectNode().put("personId", person).put("from", MONTH.atDay(day).toString())
                .put("to", MONTH.atDay(day).toString()).put("revision", entered.path("revision").asLong())
                .put("planHash", entered.path("planHash").asText());
        undo.set("absences", entered.path("absences"));
        undo.set("fixed", fixed != null ? fixed : entered.path("fixed"));
        undo.set("cells", cells != null ? cells : entered.path("cells"));
        return given().contentType(ContentType.JSON).body(undo.toString()).post("/api/plans/" + MONTH + "/absence/undo")
                .then();
    }

    JsonNode absent(String person, int day) throws Exception {
        String on = MONTH.atDay(day).toString();
        long revision = mapper.readTree(given().get("/api/periods/" + MONTH).asString()).path("revision").asLong();
        return mapper.readTree(given().contentType(ContentType.JSON)
                .body(Map.of("personId", person, "from", on, "to", on, "typeCode", "U", "revision", revision,
                        "confirm", true)).post("/api/plans/" + MONTH + "/absence").then().statusCode(200).extract()
                .asString());
    }

    @Test
    void theUndoOfAnAbsenceBringsOnlyTheRestingDutyBackThatItTook() throws Exception {
        ObjectNode period = (ObjectNode) mapper.readTree(given().get("/api/periods/" + MONTH).asString());
        ((ArrayNode) period.path("fixed")).addObject().put("personId", "P0004").put("date", MONTH.atDay(9).toString())
                .put("shiftId", "DR-N");
        savePeriod(period).statusCode(200);
        cell(MONTH, "P0002", 5, "DR-N", false).statusCode(200);
        cell(MONTH, "P0004", 9, "DR-N", true).statusCode(200);
        cell(MONTH, "P0006", 7, "DR-T", false).statusCode(200);
        JsonNode taken = absent("P0002", 5);
        rest("DR-N", true);
        undoAbsence(taken, "P0002", 5, null, null).statusCode(200);
        assertThat(shiftOf(MONTH, "P0002", 5)).isEqualTo("DR-N");
        // the same with the shift already resting, and with its fixed entry
        undoAbsence(absent("P0004", 9), "P0004", 9, null, null).statusCode(200);
        assertThat(state(MONTH).getList("restingDuties.date"))
                .containsExactlyInAnyOrder(MONTH.atDay(5).toString(), MONTH.atDay(9).toString());
        // but not one that was not there: as a cell or as a fixed duty
        JsonNode other = absent("P0006", 7);
        ArrayNode cells = mapper.createArrayNode();
        cells.addObject().put("personId", "P0006").put("date", MONTH.atDay(7).toString()).put("shiftId", "DR-N")
                .put("compRest", false).put("pinned", false);
        undoAbsence(other, "P0006", 7, cells, null).statusCode(409).body("code", equalTo("cell.restingShift"))
                .body("params.shiftId", equalTo("DR-N"));
        ArrayNode fixed = mapper.createArrayNode();
        fixed.addObject().put("personId", "P0006").put("date", MONTH.atDay(7).toString()).put("shiftId", "DR-N");
        undoAbsence(other, "P0006", 7, null, fixed).statusCode(409).body("code", equalTo("cell.restingShift"));
        assertThat(state(MONTH).getList("restingDuties")).hasSize(2);
        undoAbsence(other, "P0006", 7, null, null).statusCode(200);
        assertThat(shiftOf(MONTH, "P0006", 7)).isEqualTo("DR-T");
        // nor one that an earlier absence took, once it came back and was removed by hand
        cell(MONTH, "P0002", 5, null, false).statusCode(200);
        undoAbsence(absent("P0002", 5), "P0002", 5, taken.path("cells"), null).statusCode(409)
                .body("code", equalTo("cell.restingShift"));
    }

    @Test
    void theUndoOfAFixedDutyBringsOnlyTheRestingDutyBackThatItReplaced() throws Exception {
        cell(MONTH, "P0002", 11, "DR-N", false).statusCode(200);
        cell(MONTH, "P0004", 12, "DR-T", false).statusCode(200);
        for (String person : List.of("P0002", "P0004")) {
            int day = person.equals("P0002") ? 11 : 12;
            ObjectNode before = (ObjectNode) mapper.readTree(given().get("/api/periods/" + MONTH).asString());
            ObjectNode with = before.deepCopy();
            ((ArrayNode) with.path("fixed")).addObject().put("personId", person)
                    .put("date", MONTH.atDay(day).toString()).put("shiftId", "AN-T");
            JsonNode saved = mapper.readTree(savePeriod(with).statusCode(200).extract().asString());
            if (person.equals("P0002")) {
                rest("DR-N", true);
            }
            ObjectNode undo = before.deepCopy().put("undo", true).put("restoreHash", saved.path("planHash").asText());
            undo.set("revision", saved.path("revision"));
            ArrayNode cells = saved.path("replacedCells").deepCopy();
            assertThat(cells).hasSize(1);
            undo.set("restoreCells", cells);
            if (person.equals("P0002")) {
                savePeriod(undo).statusCode(200);
                assertThat(shiftOf(MONTH, person, day)).isEqualTo("DR-N");
            } else {
                ((ObjectNode) cells.get(0)).put("shiftId", "DR-N");
                savePeriod(undo).statusCode(409).body("code", equalTo("cell.restingShift"))
                        .body("params.personId", equalTo(person));
                assertThat(shiftOf(MONTH, person, day)).isEqualTo("AN-T");
            }
        }
    }

    @Test
    void aWishSavedWhileItsShiftIsLetRestIsRefused() throws Exception {
        ObjectNode period = (ObjectNode) mapper.readTree(given().get("/api/periods/" + MONTH).asString());
        ((ArrayNode) period.path("wishes")).addObject().put("personId", "P0002")
                .put("date", MONTH.atDay(11).toString()).put("kind", "SHIFT").put("shiftId", "DR-N");
        ObjectNode resting = shift("DR-N").put("resting", true);
        long revision = revision();
        // the save waits for the month; before it gets it, the shift is set to rest
        CompletableFuture<Integer> saved = plans.withMonths(List.of(MONTH), () -> {
            CompletableFuture<Integer> put = CompletableFuture
                    .supplyAsync(() -> savePeriod(period).extract().statusCode());
            assertThatThrownBy(() -> put.get(3, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
            masterData.update("shifts", "DR-N", resting, revision);
            return put;
        });
        assertThat(saved.get(30, TimeUnit.SECONDS)).isEqualTo(400);
        assertThat(given().get("/api/periods/" + MONTH).jsonPath().getList("wishes.findAll { it.shiftId == 'DR-N' }"))
                .isEmpty();
    }

    @Test
    void newWishesAndFixedDutiesOnARestingShiftAreRefusedAndTheOldOnesStay() throws Exception {
        ObjectNode period = (ObjectNode) mapper.readTree(given().get("/api/periods/" + MONTH).asString());
        ArrayNode wishes = (ArrayNode) period.path("wishes");
        ArrayNode fixed = (ArrayNode) period.path("fixed");
        wishes.addObject().put("personId", "P0002").put("date", MONTH.atDay(11).toString()).put("kind", "SHIFT")
                .put("shiftId", "DR-N");
        fixed.addObject().put("personId", "P0004").put("date", MONTH.atDay(12).toString()).put("shiftId", "DR-N");
        savePeriod(period).statusCode(200);
        rest("DR-N", true);

        ObjectNode more = (ObjectNode) mapper.readTree(given().get("/api/periods/" + MONTH).asString());
        savePeriod(more.deepCopy()).statusCode(200);
        more = (ObjectNode) mapper.readTree(given().get("/api/periods/" + MONTH).asString());
        for (String kind : List.of("SHIFT", "NOT_SHIFT")) {
            ObjectNode one = more.deepCopy();
            ((ArrayNode) one.path("wishes")).addObject().put("personId", "P0006").put("date",
                    MONTH.atDay(14).toString()).put("kind", kind).put("shiftId", "DR-N");
            savePeriod(one).statusCode(400).body("code", equalTo("period.invalid"))
                    .body("errors.code", equalTo(List.of("period.restingShift")))
                    .body("errors[0].params.kind", equalTo("wish")).body("errors[0].params.shiftId", equalTo("DR-N"))
                    .body("errors[0].params.personId", equalTo("P0006"));
        }
        ObjectNode one = more.deepCopy();
        ((ArrayNode) one.path("fixed")).addObject().put("personId", "P0006").put("date", MONTH.atDay(14).toString())
                .put("shiftId", "DR-N");
        savePeriod(one).statusCode(400).body("errors.code", equalTo(List.of("period.restingShift")))
                .body("errors[0].params.kind", equalTo("fixed"));
        // a duty of the previous month is no planning
        ObjectNode earlier = more.deepCopy();
        ((ArrayNode) earlier.path("previousDuties")).addObject().put("personId", "P0006")
                .put("date", MONTH.atDay(1).minusDays(1).toString()).put("shiftId", "DR-N");
        savePeriod(earlier).statusCode(200);
        // the fixed duty is planned as it is and named
        solve(MONTH, "{\"moveLimit\":1000}");
        assertThat(state(MONTH).getList("restingDuties.date")).containsExactly(MONTH.atDay(12).toString());
    }

    ValidatableResponse savePeriod(ObjectNode period) {
        return given().contentType(ContentType.JSON).body(period.toString()).put("/api/periods/" + MONTH).then();
    }

    @Test
    void anImportedPlanBringsNoNewDutyOnARestingShift() throws Exception {
        cell(MONTH, "P0002", 5, "DR-N", true).statusCode(200);
        rest("DR-N", true);
        String plan = given().get("/api/plans/" + MONTH + "/export?format=json").then().statusCode(200).extract()
                .asString();
        given().contentType(ContentType.JSON).body(plan).post("/api/plans/" + MONTH + "/import").then()
                .statusCode(200);
        given().contentType(ContentType.JSON).body(plan.replace(MONTH.atDay(5).toString(), MONTH.atDay(6).toString()))
                .post("/api/plans/" + MONTH + "/import").then().statusCode(400)
                .body("code", equalTo("planImport.restingShift")).body("params.shiftId", equalTo("DR-N"));
        assertThat(shiftOf(MONTH, "P0002", 5)).isEqualTo("DR-N");
    }

    @Test
    void nobodyIsProposedForAGapOnARestingShift() throws Exception {
        // P0002 for the normal choice, P0004 on request, P0006 a volunteer: three ways into the list
        clean();
        ObjectNode d = dataset(MONTH);
        ((ArrayNode) d.path("restrictions")).add(mapper.valueToTree(
                new Restriction("P0004", "DR-N", null, 0, RestrictionKind.ON_REQUEST, null, null)));
        ((ObjectNode) d.path("people").get(5)).put("volunteer", true);
        imported(d, "").statusCode(200);
        cell(MONTH, "P0001", 20, "AN-T", true).statusCode(200);
        String gap = "/api/plans/" + MONTH + "/candidates?areaId=DR&from=" + MONTH.atDay(9) + "T19:00&to="
                + MONTH.atDay(10) + "T07:00";
        assertThat(given().get(gap).then().statusCode(200).extract().jsonPath().getList("personId", String.class))
                .containsExactlyInAnyOrder("P0002", "P0004", "P0006");
        rest("DR-N", true);
        assertThat(given().get(gap).then().statusCode(200).extract().jsonPath().getList("personId")).isEmpty();
    }

    @Test
    void theSolverPlansNoRestingShiftAndKeepsWhatIsThere() throws Exception {
        solve(MONTH, "{\"moveLimit\":2000}");
        assertThat(shifts(MONTH)).contains("DR-N");
        clean();
        imported(dataset(MONTH), "").statusCode(200);
        cell(MONTH, "P0002", 5, "DR-N", true).statusCode(200);
        cell(MONTH, "P0004", 9, "DR-N", false).statusCode(200);
        rest("DR-N", true);
        assertThat(state(MONTH).getList("restingDuties.date"))
                .containsExactly(MONTH.atDay(5).toString(), MONTH.atDay(9).toString());
        for (String options : List.of("{\"moveLimit\":2000}", "{\"moveLimit\":2000,\"gapsOnly\":true}")) {
            solve(MONTH, options);
            assertThat(shifts(MONTH).stream().filter("DR-N"::equals)).hasSize(2);
            assertThat(shiftOf(MONTH, "P0002", 5)).isEqualTo("DR-N");
            assertThat(shiftOf(MONTH, "P0004", 9)).isEqualTo("DR-N");
            // the released duty stays released
            assertThat(state(MONTH).getList("restingDuties.pinned")).containsExactly(true, false);
        }
        // from an empty plan only the pinned one is left
        solve(MONTH, "{\"moveLimit\":2000,\"coldStart\":true}");
        assertThat(state(MONTH).getList("restingDuties.date")).containsExactly(MONTH.atDay(5).toString());
        assertThat(shifts(MONTH)).contains("DR-T", "AN-T");
    }

    static List<String> shifts(YearMonth month) {
        return state(month).getList("plan.assignments.shiftId", String.class);
    }

    @Test
    void aReopenedMonthNamesItsDutiesOnARestingShift() throws Exception {
        closed(MONTH);
        rest("DR-N", true);
        assertThat(state(MONTH).getList("restingDuties")).isEmpty();
        given().post("/api/plans/" + MONTH + "/reopen").then().statusCode(200);
        assertThat(state(MONTH).getList("restingDuties")).hasSize(3);
        assertThat(shiftOf(MONTH, "P0002", 6)).isEqualTo("DR-N");
    }

    // The master data

    @Test
    void aBodyWithoutTheFieldKeepsTheStateAndAStaleRevisionIsRefused() throws Exception {
        long before = revision();
        rest("DR-N", true);
        ObjectNode s = shift("DR-N");
        s.remove("resting");
        put(s.put("name", "Nacht")).statusCode(200).body("item.resting", equalTo(true));
        assertThat(shift("DR-N").path("resting").asBoolean()).isTrue();
        assertThat(shift("DR-N").path("name").asText()).isEqualTo("Nacht");
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(before)).body(s.toString())
                .put("/api/dataset/shifts/DR-N").then().statusCode(409).body("code", equalTo("masterdata.conflict"));
        put(s.put("resting", false)).statusCode(200);
        assertThat(shift("DR-N").has("resting")).isFalse();
    }

    @Test
    void removingAShiftOfAClosedMonthIsRefusedAndNamesTheRest() throws Exception {
        closed(MONTH);
        given().header("If-Match", String.valueOf(revision())).delete("/api/dataset/shifts/DR-N?confirm=true").then()
                .statusCode(409).body("code", equalTo("masterdata.inUseClosed"))
                .body("params.canRest", equalTo(true)).body("params.months", equalTo(MONTH.toString()));
        rest("DR-N", true);
        given().header("If-Match", String.valueOf(revision())).delete("/api/dataset/shifts/DR-N?confirm=true").then()
                .statusCode(409).body("params.canRest", equalTo(null));
        given().header("If-Match", String.valueOf(revision())).delete("/api/dataset/people/P0002?confirm=true").then()
                .statusCode(409).body("params.canRest", equalTo(null));
    }

    @Test
    void aShiftDoesNotStartToRestWhileAMonthIsPlanned() throws Exception {
        given().contentType(ContentType.JSON).body("{\"timeLimitSeconds\":60,\"moveLimit\":100000000}")
                .post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
        try {
            put(shift("DR-N").put("resting", true)).statusCode(409).body("code", equalTo("plan.solving"));
            // other changes of the shift go on
            put(shift("DR-N").put("name", "Nacht")).statusCode(200);
        } finally {
            given().post("/api/plans/" + MONTH + "/stop").then().statusCode(200);
            await().atMost(Duration.ofSeconds(60)).until(() -> !state(MONTH).getBoolean("solving"));
        }
        rest("DR-N", true);
    }

    // The import

    @Test
    void anImportWithoutAShiftOfAClosedMonthLetsItRest() throws Exception {
        closed(MONTH);
        // the same import with the shift, to compare with
        imported(dataset(NEXT), "").statusCode(200).body("warnings", equalTo(List.of()));
        Map<String, String> before = evaluated(MONTH);
        ObjectNode next = without(dataset(NEXT), "DR-N");
        given().contentType(ContentType.JSON).body(next.toString()).post("/api/import/preview").then()
                .statusCode(200);
        imported(next, "").statusCode(200).body("warnings.code", equalTo(List.of("import.restingForClosedMonth")))
                .body("warnings[0].params.shiftId", equalTo("DR-N")).body("shifts", equalTo(3));
        assertThat(shift("DR-N").path("resting").asBoolean()).isTrue();
        assertThat(shift("DR-N").path("name").asText()).isEqualTo("Disposition Nacht 19:00");
        assertThat(shift("DR-T").has("resting")).isFalse();
        Map<String, String> after = evaluated(MONTH);
        // the counts name every month with a plan, which is only this one
        assertThat(after).isEqualTo(before);
        cell(NEXT, "P0004", 5, "DR-N", true).statusCode(409).body("code", equalTo("cell.restingShift"));
        // part of the import: the next one asks nothing, and names the shift only once
        given().get("/api/dataset").then().body("changedSinceImport", equalTo(false));
        imported(next, "").statusCode(200).body("warnings", equalTo(List.of()));
        assertThat(shift("DR-N").path("resting").asBoolean()).isTrue();
        // the source has it again: it goes on resting until someone wakes it, which the answer says once
        imported(dataset(NEXT), "").statusCode(200).body("warnings.code", equalTo(List.of("import.restingReturned")))
                .body("warnings[0].params", equalTo(Map.of("shiftId", "DR-N")));
        assertThat(shift("DR-N").path("resting").asBoolean()).isTrue();
        imported(dataset(NEXT), "").statusCode(200).body("warnings", equalTo(List.of()));
        rest("DR-N", false);
        imported(dataset(NEXT), "?replace=true").statusCode(200).body("warnings", equalTo(List.of()));
        assertThat(shift("DR-N").has("resting")).isFalse();
    }

    @Test
    void aShiftLetRestByHandGoesOnRestingWhenTheSourceHasItAgain() throws Exception {
        closed(MONTH);
        rest("DR-N", true);
        ObjectNode next = without(dataset(NEXT), "DR-N");
        for (int i = 0; i < 2; i++) {
            imported(next, "?replace=true").statusCode(200).body("warnings", equalTo(List.of()));
            assertThat(shift("DR-N").path("resting").asBoolean()).isTrue();
        }
        ValidatableResponse back = imported(dataset(NEXT), "?keep=true").statusCode(200);
        assertThat(shift("DR-N").path("resting").asBoolean()).isTrue();
        back.body("warnings.code", equalTo(List.of("import.restingReturned"))).body("notes", equalTo(List.of()));
        given().get("/api/dataset").then().body("changedSinceImport", equalTo(false));
        solve(NEXT, "{\"moveLimit\":2000}");
        assertThat(shifts(NEXT)).contains("DR-T").doesNotContain("DR-N");
    }

    @Test
    void aKeptShiftGetsNoRestrictionFromTheOtherShiftsOfItsArea() throws Exception {
        for (RestrictionKind kind : List.of(RestrictionKind.NEVER, RestrictionKind.ON_REQUEST)) {
            clean();
            // P0002 works only nights, and does so in the closed month
            JsonNode row = mapper.valueToTree(new Restriction("P0002", "DR-T", null, 0, kind, null, null));
            ObjectNode first = dataset(MONTH);
            ((ArrayNode) first.path("restrictions")).add(row);
            imported(first, "").statusCode(200);
            closed(MONTH);
            ObjectNode same = dataset(NEXT);
            ((ArrayNode) same.path("restrictions")).add(row);
            imported(same, "").statusCode(200);
            Map<String, String> before = evaluated(MONTH);
            ObjectNode next = without(same.deepCopy(), "DR-N");
            for (String query : List.of("", "?replace=true", "?keep=true")) {
                imported(next, query).statusCode(200);
                assertThat(evaluated(MONTH)).as(kind + query).isEqualTo(before);
                assertThat(export().path("restrictions").findValuesAsText("shiftId")).as(kind + query)
                        .containsExactly("DR-T");
            }
        }
    }

    @Test
    void anImportLeavesOutNewInputsOnARestingShiftAndNamesThem() throws Exception {
        ObjectNode d = dataset(MONTH);
        ArrayNode fixed = (ArrayNode) d.path("periods").get(0).path("fixed");
        fixed.addObject().put("personId", "P0002").put("date", MONTH.atDay(11).toString()).put("shiftId", "DR-N");
        imported(d, "?replace=true").statusCode(200).body("warnings", equalTo(List.of()));
        cell(MONTH, "P0001", 20, "AN-T", true).statusCode(200);
        rest("DR-N", true);
        fixed.addObject().put("personId", "P0004").put("date", MONTH.atDay(12).toString()).put("shiftId", "DR-N");
        fixed.addObject().put("personId", "P0006").put("date", MONTH.atDay(12).toString()).put("shiftId", "DR-T");
        ((ArrayNode) d.path("periods").get(0).path("wishes")).addObject().put("personId", "P0006")
                .put("date", MONTH.atDay(14).toString()).put("kind", "SHIFT").put("shiftId", "DR-N");
        imported(d, "?replace=true").statusCode(200)
                .body("warnings.code", equalTo(List.of("period.restingShift", "period.restingShift")))
                .body("warnings.params.kind", equalTo(List.of("wish", "fixed")))
                .body("warnings[1].params", equalTo(Map.of("kind", "fixed", "shiftId", "DR-N", "personId", "P0004",
                        "date", MONTH.atDay(12).toString())));
        // the one the month had stays, the others are neither in the inputs nor in the plan
        JsonPath period = given().get("/api/periods/" + MONTH).jsonPath();
        assertThat(period.getList("fixed.findAll { it.shiftId == 'DR-N' }.personId")).containsExactly("P0002");
        assertThat(period.getList("fixed.findAll { it.shiftId == 'DR-T' }.personId")).contains("P0006");
        assertThat(period.getList("wishes.findAll { it.shiftId == 'DR-N' }")).isEmpty();
        assertThat(shiftOf(MONTH, "P0004", 12)).isNull();
        solve(MONTH, "{\"moveLimit\":1000}");
        assertThat(state(MONTH).getList("restingDuties.personId")).containsExactly("P0002");
    }

    @Test
    void theRestrictionsOfAKeptShiftGiveNoNewShiftOfTheAreaAState() throws Exception {
        // DR has only DR-N, where P0004 is "nur von Hand"; the source replaces it by DR-T without a restriction
        clean();
        ObjectNode d = without(dataset(MONTH), "DR-T");
        ((ArrayNode) d.path("restrictions")).add(mapper.valueToTree(
                new Restriction("P0004", "DR-N", null, 0, RestrictionKind.ON_REQUEST, null, null)));
        imported(d, "").statusCode(200);
        cell(MONTH, "P0002", 5, "DR-N", true).statusCode(200);
        close(MONTH);
        // some change of Dispofold to keep
        JsonNode person = mapper.readTree(given().get("/api/dataset").asString()).path("people").get(0);
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision()))
                .body(((ObjectNode) person).put("weeklyHours", 20).toString()).put("/api/dataset/people/P0001").then()
                .statusCode(200);
        imported(without(dataset(NEXT), "DR-N"), "?keep=true").statusCode(200).body("kept", equalTo(1));
        given().get("/api/dataset").then()
                .body("people.find { it.id == 'P0004' }.areaStates", equalTo(null))
                .body("restrictions.shiftId", equalTo(List.of("DR-N")));
    }

    @Test
    void anImportWithoutAShiftOfOpenMonthsOnlyRemovesItAsBefore() throws Exception {
        cell(MONTH, "P0002", 5, "DR-N", true).statusCode(200);
        cell(MONTH, "P0006", 9, "DR-T", true).statusCode(200);
        imported(without(dataset(NEXT), "DR-N"), "").statusCode(200).body("warnings", equalTo(List.of()))
                .body("shifts", equalTo(2));
        assertThat(shift("DR-N")).isNull();
        assertThat(shiftOf(MONTH, "P0002", 5)).isNull();
        assertThat(shiftOf(MONTH, "P0006", 9)).isEqualTo("DR-T");
        assertThat(export().path("version").asInt()).isEqualTo(2);
    }

    @Test
    void anInputOfAClosedMonthKeepsItsShiftToo() throws Exception {
        ObjectNode period = (ObjectNode) mapper.readTree(given().get("/api/periods/" + MONTH).asString());
        ((ArrayNode) period.path("wishes")).addObject().put("personId", "P0002")
                .put("date", MONTH.atDay(11).toString()).put("kind", "SHIFT").put("shiftId", "DR-N");
        savePeriod(period).statusCode(200);
        cell(MONTH, "P0006", 9, "DR-T", true).statusCode(200);
        close(MONTH);
        imported(without(dataset(NEXT), "DR-N"), "").statusCode(200);
        assertThat(shift("DR-N").path("resting").asBoolean()).isTrue();
    }

    @Test
    void theKeptShiftHasItsAreaItsRestrictionsAndTheStatesOfTheArea() throws Exception {
        clean();
        ObjectNode d = dataset(MONTH);
        ArrayNode rows = (ArrayNode) d.path("restrictions");
        // P0002 never does the night on Mondays, P0004 is "nur von Hand" in the whole area
        rows.add(mapper.valueToTree(new Restriction("P0002", "DR-N", null, 1, RestrictionKind.NEVER, null, null)));
        for (String s : List.of("DR-T", "DR-N")) {
            rows.add(mapper.valueToTree(new Restriction("P0004", s, null, 0, RestrictionKind.ON_REQUEST, null, null)));
        }
        imported(d, "").statusCode(200);
        closed(MONTH);
        // the source knows the restrictions of its own shifts only
        ObjectNode next = without(dataset(NEXT), "DR-N");
        ((ArrayNode) next.path("restrictions")).add(mapper.valueToTree(
                new Restriction("P0004", "DR-T", null, 0, RestrictionKind.ON_REQUEST, null, null)));
        imported(next, "?replace=true").statusCode(200);
        given().get("/api/dataset").then()
                .body("people.find { it.id == 'P0004' }.areaStates", equalTo(Map.of("DR", "ON_REQUEST")))
                .body("restrictions.personId", equalTo(List.of("P0002")))
                .body("restrictions[0].shiftId", equalTo("DR-N"));
        // the whole area gone from the source
        ObjectNode later = without(without(dataset(NEXT.plusMonths(1)), "DR-N"), "DR-T");
        ((ArrayNode) later.path("areas")).remove(1);
        ArrayNode demand = (ArrayNode) later.path("demand");
        demand.remove(2);
        demand.remove(1);
        for (JsonNode p : later.path("people")) {
            ((ObjectNode) p).putArray("areaIds").add("AN");
        }
        imported(later, "?replace=true").statusCode(200);
        assertThat(shift("DR-N").path("resting").asBoolean()).isTrue();
        assertThat(shift("DR-T").path("resting").asBoolean()).isTrue();
        given().get("/api/dataset").then().body("areas.id", equalTo(List.of("AN", "DR")));
        given().get("/api/plans/" + MONTH + "/export?format=csv").then().statusCode(200);
    }

    @Test
    void aShiftSetToRestInDispofoldKeepsRestingThroughImports() throws Exception {
        rest("DR-N", true);
        for (String query : List.of("?keep=true", "?replace=true", "")) {
            JsonPath summary = imported(dataset(MONTH), query).statusCode(200).extract().jsonPath();
            assertThat(shift("DR-N").path("resting").asBoolean()).as(query).isTrue();
            // no note of a change left behind: it was not
            assertThat(summary.getList("notes")).isEmpty();
            given().get("/api/dataset").then().body("changedSinceImport", equalTo(false));
        }
        rest("DR-N", false);
        imported(dataset(MONTH), "?replace=true").statusCode(200);
        assertThat(shift("DR-N").has("resting")).isFalse();
    }
}
