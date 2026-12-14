package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.Plan;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.PlanStatus;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A stored cell, not pinned, never differs from the month's fixed duty of its day: the analysis counts the fixed
 * duty, so the stored plan shows it too. The test data fix P0003 on the first of the month to AN-T.
 */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class FixedDutyCellsTest {

    static final YearMonth MONTH = YearMonth.of(2049, 4);
    static final LocalDate FIXED = MONTH.atDay(1);

    @Inject
    ObjectMapper mapper;

    @BeforeEach
    void imported() throws Exception {
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(MONTH)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
    }

    /** The stored cell of P0003 on the fixed day. */
    Map<String, Object> fixedCell() {
        return given().get("/api/plans/" + MONTH).then().statusCode(200).extract().jsonPath()
                .getMap("plan.assignments.find { it.personId == 'P0003' && it.date == '" + FIXED + "' }");
    }

    void assertShowsFixed() {
        Map<String, Object> c = fixedCell();
        assertThat(c).as("cell on the fixed day").isNotNull();
        assertThat(c.get("shiftId")).isEqualTo("AN-T");
        assertThat(c.get("pinned")).isEqualTo(true);
    }

    @Test
    void aCellSetWithoutPinOnAFixedDayBecomesTheFixedDuty() throws Exception {
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0003", FIXED, null, false, false)))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        assertShowsFixed();
    }

    @Test
    void anImportedPlanFollowsTheFixedDuties() throws Exception {
        Plan plan = new Plan(Plan.FORMAT, 1, MONTH, PlanStatus.STOPPED, null, 0, Instant.now(),
                List.of(new PlanAssignment("P0003", FIXED, null, false, false),
                        new PlanAssignment("P0001", FIXED, "AN-T", false, false)),
                null);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(plan))
                .post("/api/plans/" + MONTH + "/import").then().statusCode(200);
        assertShowsFixed();
    }

    @Test
    void aShiftRemovedWithItsCellLeavesTheFixedDutyInThePlan() throws Exception {
        // a planner pins P0003 to a new AN shift over the fixed duty, then the shift is removed with its cells
        long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        String shift = given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision))
                .body("{\"areaId\":\"AN\",\"code\":\"AX\",\"name\":\"Annahme kurz\",\"start\":\"08:00\","
                        + "\"end\":\"12:00\"}")
                .post("/api/dataset/shifts").then().statusCode(200).extract().jsonPath().getString("key");
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0003", FIXED, shift, false, true)))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        // the person has more cells in the plan, as after a solve
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0003", FIXED.plusDays(1), null, false, false)))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        given().header("If-Match", String.valueOf(revision)).delete("/api/dataset/shifts/" + shift + "?confirm=true")
                .then().statusCode(200);
        assertShowsFixed();
    }

    @Test
    void anUndoneAbsenceDoesNotLeaveAFreeCellOnAFixedDay() throws Exception {
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0001", FIXED, "AN-T", false, true)))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        long revision = given().get("/api/periods/" + MONTH).then().extract().jsonPath().getLong("revision");
        JsonPath change = given().contentType(ContentType.JSON).body("{\"personId\":\"P0003\",\"from\":\"" + FIXED
                + "\",\"to\":\"" + FIXED + "\",\"typeCode\":\"U\",\"revision\":" + revision + ",\"confirm\":true}")
                .post("/api/plans/" + MONTH + "/absence").then().statusCode(200).extract().jsonPath();
        // the cells sent back hold the day free and not pinned
        List<Map<String, Object>> cells = change.getList("cells");
        List<Object> sent = new java.util.ArrayList<>();
        for (Map<String, Object> c : cells) {
            sent.add(c.get("personId").equals("P0003") && c.get("date").equals(FIXED.toString())
                    ? Map.of("personId", "P0003", "date", FIXED.toString(), "pinned", false, "compRest", false)
                    : c);
        }
        if (sent.isEmpty()) {
            sent.add(Map.of("personId", "P0003", "date", FIXED.toString(), "pinned", false, "compRest", false));
        }
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(Map.of("personId", "P0003", "from",
                FIXED.toString(), "to", FIXED.toString(), "revision", change.getLong("revision"), "absences",
                change.getList("absences"), "fixed", change.getList("fixed"), "cells", sent, "planHash",
                change.getString("planHash")))).post("/api/plans/" + MONTH + "/absence/undo").then().statusCode(200);
        assertShowsFixed();
    }
}
