package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;

/** Two planners change the rules from the same state: the second save conflicts instead of undoing the first. */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class RulesConflictTest {

    @Test
    void aSaveBasedOnAnOlderRevisionConflicts() {
        String read = given().get("/api/rules").then().statusCode(200).extract().asString();

        // A raises the daily rest
        given().contentType(ContentType.JSON).body(read.replace("\"minDailyRestHours\":11.0", "\"minDailyRestHours\":12.0"))
                .put("/api/rules").then().statusCode(200).body("minDailyRestHours", equalTo(12.0f));
        // B saves the form read before: nothing changes
        given().contentType(ContentType.JSON).body(read).put("/api/rules").then().statusCode(409)
                .body("code", equalTo("rules.conflict"));
        given().get("/api/rules").then().body("minDailyRestHours", equalTo(12.0f));

        long revision = JsonPath.from(read).getLong("revision");
        given().get("/api/rules").then().body("revision", equalTo((int) revision + 1));

        // the header counts as well, and a save without a revision is refused
        String now = given().get("/api/rules").then().extract().asString();
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision)).body(now.replaceAll(
                ",?\"revision\":[0-9]+", "")).put("/api/rules").then().statusCode(409);
        given().contentType(ContentType.JSON).body(now.replaceAll(",?\"revision\":[0-9]+", "")).put("/api/rules")
                .then().statusCode(428).body("code", equalTo("rules.revisionMissing"));
        given().contentType(ContentType.JSON).body(now.replace("\"minDailyRestHours\":12.0", "\"minDailyRestHours\":11.0"))
                .put("/api/rules").then().statusCode(200).body("revision", equalTo((int) revision + 2));
    }
}
