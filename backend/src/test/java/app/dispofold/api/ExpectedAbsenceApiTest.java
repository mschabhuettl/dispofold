package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.util.List;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.Dataset;
import app.dispofold.model.Period;
import app.dispofold.model.PlanAssignment;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/** A month closing keeps the hours credited by absences in the history, and the next month expects them. */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class ExpectedAbsenceApiTest {

    @Inject
    ObjectMapper mapper;

    @Test
    void closingAMonthKeepsTheAbsenceHoursAndTheNextMonthExpectsThem() throws Exception {
        YearMonth month = YearMonth.of(2068, 4);
        YearMonth next = month.plusMonths(1);
        // P0001 has a holiday on 3 April (a Tuesday), the others no absence
        Dataset d = TestData.dataset(month);
        Dataset both = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), d.history(),
                List.of(d.periods().get(0), new Period(next, List.of(), List.of(), List.of(), List.of())));
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(both))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        try {
            given().contentType(ContentType.JSON)
                    .body(mapper.writeValueAsString(new PlanAssignment("P0002", month.atDay(2), "AN-T", false, false)))
                    .put("/api/plans/" + month + "/cells").then().statusCode(200);
            Float absent = given().get("/api/plans/" + month + "/people/P0001").then().statusCode(200).extract()
                    .path("stats.absenceHours");
            assertThat(absent).isPositive();
            // the imported history has no absence hours: nothing to expect yet
            assertThat(given().get("/api/plans/" + next + "/people/P0001").then().statusCode(200).extract()
                    .<Object>path("stats.expectedAbsenceHours")).isNull();
            var closed = given().post("/api/plans/" + month + "/finalize").then().statusCode(200).extract();
            assertThat(closed.<Float>path("find { it.personId == 'P0001' }.absenceHours")).isEqualTo(absent);
            // a month without absence is written as 0, so it lowers the mean instead of being left out
            assertThat(closed.<Float>path("find { it.personId == 'P0002' }.absenceHours")).isZero();
            assertThat(given().get("/api/plans/" + next + "/people/P0001").then().statusCode(200).extract()
                    .<Float>path("stats.expectedAbsenceHours")).isEqualTo(absent);
            assertThat(given().get("/api/plans/" + next + "/people/P0002").then().statusCode(200).extract()
                    .<Float>path("stats.expectedAbsenceHours")).isZero();
        } finally {
            given().post("/api/plans/" + month + "/reopen");
        }
    }
}
