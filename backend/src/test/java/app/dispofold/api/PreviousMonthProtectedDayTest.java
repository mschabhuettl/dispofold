package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import app.dispofold.model.PlanAssignment;
import app.dispofold.solver.ConstraintCatalog;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/**
 * With the real solver: a night on the last day of an open month planned in Dispofold, and a vacation day entered
 * afterwards on the first of the next month. The rule hits the night in the month it is planned in; the next month
 * names it without counting it.
 */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class PreviousMonthProtectedDayTest {

    static final YearMonth MONTH = YearMonth.of(2051, 4);
    static final YearMonth BEFORE = MONTH.minusMonths(1);

    @Inject
    ObjectMapper mapper;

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

    @Test
    void aNightBeforeAVacationDayEnteredLaterIsHardInItsMonthAndNamedInTheNext() throws Exception {
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(TestData.withVacationProtectingTheWholeDay(TestData.dataset(MONTH))))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        cell(BEFORE, new PlanAssignment("P0002", BEFORE.atEndOfMonth(), "DR-N", false, true));
        cell(MONTH, new PlanAssignment("P0004", MONTH.atDay(5), "AN-T", false, true));
        assertThat(matches(BEFORE)).isZero();

        // the vacation day on the first of the month, entered after the night was planned
        long revision = given().get("/api/periods/" + MONTH).then().extract().jsonPath().getLong("revision");
        String period = "{\"month\":null,\"absences\":[{\"personId\":\"P0001\",\"date\":\"" + MONTH.atDay(3)
                + "\",\"typeCode\":\"U\"},{\"personId\":\"P0002\",\"date\":\"" + MONTH.atDay(1)
                + "\",\"typeCode\":\"U\"}],\"wishes\":[],\"fixed\":[],\"previousDuties\":[]}";
        given().contentType(ContentType.JSON).header("If-Match", revision).body(period)
                .put("/api/periods/" + MONTH).then().statusCode(200);

        // hard where it can be changed: in the month before
        assertThat(matches(BEFORE)).isEqualTo(1);
        // the month itself does not count it, but names person, day and shift
        assertThat(matches(MONTH)).isZero();
        given().get("/api/plans/" + MONTH).then().body("previousIntoProtectedDay.size()", equalTo(1))
                .body("previousIntoProtectedDay[0].personId", equalTo("P0002"))
                .body("previousIntoProtectedDay[0].date", equalTo(BEFORE.atEndOfMonth().toString()))
                .body("previousIntoProtectedDay[0].shiftId", equalTo("DR-N"));
        given().get("/api/plans/" + BEFORE).then().body("previousIntoProtectedDay.size()", equalTo(0));
    }
}
