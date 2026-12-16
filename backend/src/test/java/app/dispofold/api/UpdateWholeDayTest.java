package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

import java.time.Duration;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import app.dispofold.model.AbsenceType;
import app.dispofold.model.Dataset;
import app.dispofold.model.PlanAssignment;
import app.dispofold.solver.ConstraintCatalog;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/** What an update to the whole day protection shows on months planned and closed before. */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class UpdateWholeDayTest {

    @Inject
    ObjectMapper mapper;

    private void load(YearMonth month, Boolean vacation, Boolean rest) throws Exception {
        Dataset d = TestData.dataset(month);
        List<AbsenceType> types = d.absenceTypes().stream().map(t -> new AbsenceType(t.code(), t.name(),
                t.reducesTarget(), t.chargesAccount(), t.compensatoryRest(), t.color(), t.credit(), t.sick(),
                t.code().equals("U") ? vacation : rest)).toList();
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), types, d.people(), d.restrictions(), d.history(), d.periods());
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(changed))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
    }

    /** The type without a whole day setting, as a dataset stored before the setting existed. */
    private void withoutSetting(String code) throws Exception {
        Map<String, Object> type = given().get("/api/dataset").then().extract().jsonPath()
                .getMap("absenceTypes.find { it.code == '" + code + "' }");
        type.remove("wholeDay");
        long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        given().contentType(ContentType.JSON).header("If-Match", revision).body(mapper.writeValueAsString(type))
                .put("/api/dataset/absenceTypes/" + code).then().statusCode(200);
    }

    private void cell(YearMonth month, PlanAssignment a) throws Exception {
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(a))
                .put("/api/plans/" + month + "/cells").then().statusCode(200);
    }

    private int matches(YearMonth month) {
        List<Map<String, Object>> constraints = given().get("/api/plans/" + month + "/analysis").then()
                .statusCode(200).extract().path("constraints");
        return constraints.stream().filter(c -> ConstraintCatalog.DUTY_INTO_PROTECTED_DAY.equals(c.get("id")))
                .mapToInt(c -> ((Number) c.get("matches")).intValue()).sum();
    }

    private boolean stale(YearMonth month) {
        return given().get("/api/plans/" + month).then().extract().path("stale");
    }

    private String exportName(YearMonth month) {
        return given().get("/api/plans/" + month + "/export?format=csv").then().statusCode(200).extract()
                .header("Content-Disposition");
    }

    @Test
    void anOpenPlannedMonthIsStaleAfterTheUpdateThroughTheTypesThatDoNotProtect() throws Exception {
        YearMonth month = YearMonth.of(2052, 5);
        // Before the setting the fingerprint had no whole day field; now it is written only for types that do
        // not protect, so a dataset whose types all protect is fingerprinted as before the update.
        load(month, true, true);
        given().contentType(ContentType.JSON).body("{\"timeLimitSeconds\":2}").post("/api/plans/" + month + "/solve")
                .then().statusCode(202);
        await().atMost(Duration.ofSeconds(30))
                .until(() -> !given().get("/api/plans/" + month).then().extract().<Boolean>path("solving"));
        assertThat(stale(month)).isFalse();
        // vacation without a setting still protects: the fingerprint stays
        withoutSetting("U");
        assertThat(stale(month)).isFalse();
        // compensatory rest without a setting protects too (since 0.57.0): the fingerprint stays
        withoutSetting("ER");
        assertThat(stale(month)).isFalse();

        // kept as it is with a duty into a protected day: a hard violation, but the month closes and exports
        long revision = given().get("/api/periods/" + month).then().extract().jsonPath().getLong("revision");
        String period = "{\"month\":null,\"absences\":[{\"personId\":\"P0002\",\"date\":\"" + month.atDay(11)
                + "\",\"typeCode\":\"U\"}],\"wishes\":[],\"fixed\":[],\"previousDuties\":[]}";
        given().contentType(ContentType.JSON).header("If-Match", revision).body(period)
                .put("/api/periods/" + month).then().statusCode(200);
        cell(month, new PlanAssignment("P0002", month.atDay(10), "DR-N", false, true));
        assertThat(stale(month)).isTrue();
        assertThat(matches(month)).isEqualTo(1);
        given().post("/api/plans/" + month + "/finalize").then().statusCode(200);
        try {
            assertThat(exportName(month)).contains("mit-verstoessen");
        } finally {
            // no closed month left for the other tests (it keeps the people it has in later imports)
            given().post("/api/plans/" + month + "/reopen").then().statusCode(200);
        }
    }

    @Test
    void aClosedMonthStaysAsItWasButItsAnalysisAndExportCountTheNewViolation() throws Exception {
        YearMonth month = YearMonth.of(2052, 8);
        // no type protecting the whole day, as before the rule
        load(month, false, false);
        long revision = given().get("/api/periods/" + month).then().extract().jsonPath().getLong("revision");
        String period = "{\"month\":null,\"absences\":[{\"personId\":\"P0002\",\"date\":\"" + month.atDay(11)
                + "\",\"typeCode\":\"U\"}],\"wishes\":[],\"fixed\":[],\"previousDuties\":[]}";
        given().contentType(ContentType.JSON).header("If-Match", revision).body(period)
                .put("/api/periods/" + month).then().statusCode(200);
        cell(month, new PlanAssignment("P0002", month.atDay(10), "DR-N", false, true));
        assertThat(matches(month)).isZero();
        assertThat(exportName(month)).doesNotContain("mit-verstoessen");
        given().post("/api/plans/" + month + "/finalize").then().statusCode(200);
        try {
            Object cells = given().get("/api/plans/" + month).then().extract().path("plan.assignments");
            Object history = given().get("/api/dataset").then().extract().path(
                    "history.findAll { it.month == '" + month + "' }");

            // the update: vacation without a setting protects the whole day
            withoutSetting("U");
            given().get("/api/plans/" + month).then().body("plan.status", equalTo("CLOSED"))
                    .body("stale", equalTo(false)).body("hardViolations", nullValue());
            assertThat((Object) given().get("/api/plans/" + month).then().extract().path("plan.assignments"))
                    .isEqualTo(cells);
            assertThat((Object) given().get("/api/dataset").then().extract().path(
                    "history.findAll { it.month == '" + month + "' }")).isEqualTo(history);
            // counted fresh on the inputs as they are now
            assertThat(matches(month)).isEqualTo(1);
            assertThat(exportName(month)).contains("mit-verstoessen");
        } finally {
            given().post("/api/plans/" + month + "/reopen").then().statusCode(200);
        }
    }

    @Test
    void theStateGivesTheStoredCountOfHardViolationsOnlyWhileItIsTheCurrentOne() throws Exception {
        // a month whose previous month has no plan: closing it needs no other month closed first
        YearMonth month = YearMonth.of(2052, 11);
        // no type protecting the whole day; the vacation is there before the plan, so the planning inputs stay
        load(month, false, false);
        long revision = given().get("/api/periods/" + month).then().extract().jsonPath().getLong("revision");
        String period = "{\"month\":null,\"absences\":[{\"personId\":\"P0002\",\"date\":\"" + month.atDay(11)
                + "\",\"typeCode\":\"U\"}],\"wishes\":[],\"fixed\":[],\"previousDuties\":[]}";
        given().contentType(ContentType.JSON).header("If-Match", revision).body(period)
                .put("/api/periods/" + month).then().statusCode(200);
        given().contentType(ContentType.JSON).body("{\"timeLimitSeconds\":2}").post("/api/plans/" + month + "/solve")
                .then().statusCode(202);
        await().atMost(Duration.ofSeconds(30))
                .until(() -> !given().get("/api/plans/" + month).then().extract().<Boolean>path("solving"));
        // a night into the vacation, counted on the rules as they are: no hit, the stored count is the current one
        cell(month, new PlanAssignment("P0002", month.atDay(10), "DR-N", false, true));
        assertThat(matches(month)).isZero();
        int counted = given().get("/api/plans/" + month + "/analysis").then().extract().path("hardViolations");
        given().get("/api/plans/" + month).then().body("stale", equalTo(false))
                .body("hardViolations", equalTo(counted));

        // the update: vacation protects the whole day; the analysis counts the hit, the state gives no stale 0
        withoutSetting("U");
        assertThat(matches(month)).isPositive();
        given().get("/api/plans/" + month).then().body("stale", equalTo(true)).body("hardViolations", nullValue());
        // closed as it is, still no stale count; the plan keeps its stored number for the saved plan
        given().post("/api/plans/" + month + "/finalize").then().statusCode(200);
        try {
            given().get("/api/plans/" + month).then().body("plan.status", equalTo("CLOSED"))
                    .body("hardViolations", nullValue());
        } finally {
            given().post("/api/plans/" + month + "/reopen").then().statusCode(200);
        }
        given().get("/api/plans/" + month).then().body("hardViolations", nullValue());
    }
}
