package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;

import java.time.YearMonth;

import jakarta.inject.Inject;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.PlanAssignment;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

import org.junit.jupiter.api.Test;

/** The counts of the stored plans against a rule and rule candidates: per month, without names. */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class RuleCountsApiTest {

    @Inject
    ObjectMapper mapper;

    @Test
    void everyStoredPlanIsCountedWithoutNames() throws Exception {
        YearMonth imported = YearMonth.of(2048, 2);
        YearMonth month = imported.plusMonths(1);
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(TestData.withVacationProtectingTheWholeDay(TestData.dataset(imported))))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        // a night into a vacation day
        given().contentType(ContentType.JSON).header("If-Match", "0").body("{\"absences\":[{\"personId\":\"P0006\","
                + "\"date\":\"" + month.atDay(6) + "\",\"typeCode\":\"U\"}],\"wishes\":[],\"fixed\":[],"
                + "\"previousDuties\":[]}").put("/api/periods/" + month).then().statusCode(200);
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0006", month.atDay(5), "DR-N", false, true)))
                .put("/api/plans/" + month + "/cells").then().statusCode(200);
        String body = given().get("/api/data/counts").then().statusCode(200)
                .body("month", hasItem(month.toString()))
                .body("find { it.month == '" + month + "' }.intoProtectedAbsence", equalTo(1))
                .extract().asString();
        org.assertj.core.api.Assertions.assertThat(body).doesNotContain("P0006");
    }
}
