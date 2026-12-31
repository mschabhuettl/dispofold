package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;

/**
 * A demand rule whose window lies on the day after its start day ({@code nextDay}): the version of the dataset with
 * one, import and export, changes of the master data and the fingerprint of the months.
 */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class NextDayDemandTest {

    static final YearMonth MONTH = YearMonth.of(2073, 5);

    @Inject
    ObjectMapper mapper;

    @Inject
    DataSource dataSource;

    @Inject
    PlanService plans;

    @BeforeEach
    void start() throws Exception {
        clean();
        imported(dataset(), "").statusCode(200);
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

    ObjectNode dataset() {
        return mapper.valueToTree(TestData.withVacationProtectingTheWholeDay(TestData.dataset(MONTH)));
    }

    /** The dataset with a window of DR from 05:00 to 07:00 on the day after each Monday. */
    ObjectNode withNextDay() {
        ObjectNode d = dataset();
        ((ArrayNode) d.path("demand")).add(rule());
        return d;
    }

    ObjectNode rule() {
        ObjectNode r = mapper.createObjectNode().put("areaId", "DR");
        r.putArray("days").add("MON");
        return r.putNull("date").put("from", "05:00").put("to", "07:00").put("min", 1).putNull("max")
                .put("nextDay", true);
    }

    static ValidatableResponse imported(JsonNode d, String query) {
        return given().contentType(ContentType.JSON).body(d.toString()).post("/api/import/dataset" + query).then();
    }

    String exported() {
        return given().get("/api/dataset/export").then().statusCode(200).extract().asString();
    }

    JsonNode export() throws Exception {
        return mapper.readTree(exported());
    }

    static ValidatableResponse send(String method, String path, Object body) {
        long revision = given().get("/api/dataset").then().statusCode(200).extract().jsonPath().getLong("revision");
        var request = given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision));
        return (body == null ? request : request.body(body.toString())).request(method, "/api/dataset/" + path)
                .then();
    }

    void rest(String id, boolean resting) throws Exception {
        for (JsonNode s : export().path("shifts")) {
            if (s.path("id").asText().equals(id)) {
                send("PUT", "shifts/" + id, ((ObjectNode) s).put("resting", resting)).statusCode(200);
            }
        }
    }

    // The format

    @Test
    void onlyADatasetWithANextDayRuleHasVersion4() throws Exception {
        assertThat(export().path("version").asInt()).isEqualTo(2);
        assertThat(exported()).doesNotContain("nextDay");
        send("POST", "demand", rule()).statusCode(200);
        JsonNode file = export();
        assertThat(file.path("version").asInt()).isEqualTo(4);
        assertThat(file.path("demand").findValuesAsText("nextDay")).containsExactly("true");
        assertThat(file.path("demand").get(3)).isEqualTo(rule());
        JsonNode anonymous = mapper.readTree(given().get("/api/data/anonymized?month=" + MONTH).then().statusCode(200)
                .extract().asString()).path("dataset");
        assertThat(anonymous.path("version").asInt()).isEqualTo(4);
        assertThat(anonymous.path("demand").get(3)).isEqualTo(rule());
        // its own file comes back the same
        clean();
        imported(file, "").statusCode(200);
        assertThat(export()).isEqualTo(file);
        // with a resting shift too it stays 4, with only that one it is 3
        rest("DR-T", true);
        assertThat(export().path("version").asInt()).isEqualTo(4);
        send("DELETE", "demand/3", null).statusCode(200);
        assertThat(export().path("version").asInt()).isEqualTo(3);
        rest("DR-T", false);
        assertThat(export().path("version").asInt()).isEqualTo(2);
        assertThat(exported()).doesNotContain("nextDay");
    }

    @Test
    void versions2To4AreReadAndWrittenByWhatIsInTheFile() throws Exception {
        for (int version : new int[] { 2, 3, 4 }) {
            clean();
            imported(dataset().put("version", version), "").statusCode(200);
            assertThat(export().path("version").asInt()).isEqualTo(2);
            clean();
            imported(withNextDay().put("version", version), "").statusCode(200);
            assertThat(export().path("version").asInt()).isEqualTo(4);
        }
        // the warnings of an import name a window no duty of the start day reaches
        ObjectNode late = withNextDay();
        ((ObjectNode) late.path("demand").get(3)).put("to", "13:00");
        imported(late, "?replace=true").statusCode(200).body("warnings.code", hasItem("import.nextDayLate"));
        clean();
        imported(withNextDay().put("version", 5), "").statusCode(400)
                .body("errors[0].code", equalTo("import.version")).body("errors[0].params.version", equalTo(5));
    }

    @Test
    void aRuleSayingFalseIsWrittenAndFingerprintedAsWithoutTheField() throws Exception {
        String before = exported();
        String hash = plans.inputHash(MONTH);
        clean();
        ObjectNode d = dataset();
        d.path("demand").forEach(r -> ((ObjectNode) r).put("nextDay", false));
        imported(d, "").statusCode(200);
        assertThat(exported()).isEqualTo(before);
        assertThat(plans.inputHash(MONTH)).isEqualTo(hash);
        // the same window on the start day is another demand
        send("POST", "demand", rule().put("nextDay", false)).statusCode(200);
        String sameDay = plans.inputHash(MONTH);
        send("PUT", "demand/3", rule()).statusCode(200);
        assertThat(plans.inputHash(MONTH)).isNotEqualTo(sameDay);
    }

    // The plan

    @Test
    void aSolvedMonthHasTheWindowOfItsLastDayInItsCoverage() throws Exception {
        // the night after midnight as windows for the day after, one of them past every duty of the day before
        ObjectNode d = dataset();
        ObjectNode night = (ObjectNode) d.path("demand").get(2);
        night.put("to", "00:00");
        ((ArrayNode) d.path("demand")).add(night.deepCopy().put("from", "00:00").put("to", "07:00").put("nextDay", true))
                .add(night.deepCopy().put("from", "08:00").put("to", "10:00").put("nextDay", true));
        imported(d, "?replace=true").statusCode(200);
        given().contentType(ContentType.JSON).body("{\"moveLimit\":1000}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(60))
                .until(() -> !given().get("/api/plans/" + MONTH).jsonPath().getBoolean("solving"));
        JsonNode coverage = mapper.readTree(given().get("/api/plans/" + MONTH + "/coverage/DR").asString());
        String next = MONTH.plusMonths(1).atDay(1).toString();
        List<String> after = new ArrayList<>();
        coverage.forEach(s -> {
            if (s.path("from").asText().startsWith(next)) {
                after.add(s.path("from").asText() + " " + s.path("required"));
            }
        });
        assertThat(after).containsExactly(next + "T00:00:00 1", next + "T08:00:00 1");
    }

    // The master data

    @Test
    void changesOfTheMasterDataAreStillCheckedInVersion4() throws Exception {
        send("POST", "demand", rule()).statusCode(200);
        send("PUT", "demand/0", rule().put("areaId", "XX")).statusCode(400).body("code", equalTo("masterdata.invalid"))
                .body("errors.code", hasItem("import.unknownArea"));
        send("POST", "demand", rule().put("min", -1)).statusCode(400)
                .body("errors.code", hasItem("import.badDemand"));
        // the window ends on the day after, and what is changed is checked with the rule beside it
        send("PUT", "demand/3", rule().put("from", "23:00")).statusCode(400).body("code", equalTo("masterdata.invalid"))
                .body("errors.code", hasItem("import.badNextDayWindow"));
        send("PUT", "demand/2", rule().put("to", "00:00")).statusCode(400)
                .body("errors.code", hasItem("import.badNextDayWindow"));
        ObjectNode file = (ObjectNode) export();
        assertThat(file.path("version").asInt()).isEqualTo(4);
        ((ObjectNode) file.path("shifts").get(1)).put("areaId", "XX");
        imported(file, "?replace=true").statusCode(400).body("errors.code", hasItem("import.unknownArea"));
    }

    @Test
    void aBodyWithoutTheFieldKeepsIt() throws Exception {
        // a page that does not know the field changes the staffing of the rule
        send("POST", "demand", rule()).statusCode(200);
        ObjectNode body = rule().put("min", 2);
        body.remove("nextDay");
        send("PUT", "demand/3", body).statusCode(200);
        assertThat(export().path("demand").get(3)).isEqualTo(rule().put("min", 2));
        send("PUT", "demand/3", rule().put("nextDay", false)).statusCode(200);
        assertThat(export().path("demand").get(3).has("nextDay")).isFalse();
    }

    @Test
    void aClosedMonthIsEvaluatedAsIfAShiftDidNotRestInVersion4Too() throws Exception {
        send("POST", "demand", rule()).statusCode(200);
        given().contentType(ContentType.JSON).body(Map.of("personId", "P0002", "date", MONTH.atDay(5).toString(),
                "shiftId", "DR-N", "pinned", true)).put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        given().post("/api/plans/" + MONTH + "/finalize").then().statusCode(200);
        String analysis = given().get("/api/plans/" + MONTH + "/analysis").asString();
        String hash = plans.inputHash(MONTH);
        rest("DR-N", true);
        assertThat(export().path("version").asInt()).isEqualTo(4);
        assertThat(plans.inputHash(MONTH)).isEqualTo(hash);
        assertThat(given().get("/api/plans/" + MONTH + "/analysis").asString()).isEqualTo(analysis);
    }
}
