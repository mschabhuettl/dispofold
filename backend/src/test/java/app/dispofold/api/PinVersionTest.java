package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;

import java.time.Duration;
import java.time.YearMonth;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/**
 * Pin and unpin act on the plan the window shows: they carry its version (the time it was last written, plan.updated),
 * and a window whose plan was changed meanwhile, by another window or by a restore, is refused.
 */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class PinVersionTest {

    static final YearMonth MONTH = YearMonth.of(2063, 5);

    @Inject
    ObjectMapper mapper;

    @Inject
    FakePlanningFacade facade;

    String version() {
        return given().get("/api/plans/" + MONTH).then().statusCode(200).extract().jsonPath().getString("plan.updated");
    }

    void solved() throws Exception {
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(MONTH)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
        await().atMost(Duration.ofSeconds(20)).until(() -> !facade.isSolving(MONTH) && !given()
                .get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving"));
    }

    @Test
    void pinAndUnpinNeedTheVersionOfThePlanTheWindowShows() throws Exception {
        solved();
        for (String action : new String[] { "pin", "unpin" }) {
            String path = "/api/plans/" + MONTH + "/" + action;
            given().post(path).then().statusCode(428).body("code", equalTo("plan.versionMissing"));
            given().header("If-Match", "2001-01-01T00:00:00Z").post(path).then().statusCode(409)
                    .body("code", equalTo("plan.changed"));
            given().header("If-Match", "kein Zeitpunkt").post(path).then().statusCode(409)
                    .body("code", equalTo("plan.changed"));
            given().header("If-Match", version()).post(path).then().statusCode(200);
        }
    }

    @Test
    void aWindowThatSawAnOlderPlanIsRefusedAfterAnotherWindowChangedIt() throws Exception {
        solved();
        String seen = version();
        // another window sets a cell
        given().contentType(ContentType.JSON).body(Map.of("personId", "P0002", "date", MONTH.atDay(5).toString(),
                "shiftId", "DR-N", "compRest", false, "pinned", true))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        for (String action : new String[] { "pin", "unpin" }) {
            given().header("If-Match", seen).post("/api/plans/" + MONTH + "/" + action).then().statusCode(409)
                    .body("code", equalTo("plan.changed"));
        }
        given().header("If-Match", version()).post("/api/plans/" + MONTH + "/pin").then().statusCode(200);
    }

    @Test
    void planningAndClosingNeedTheVersionToo() throws Exception {
        solved();
        for (String action : new String[] { "solve", "finalize" }) {
            String path = "/api/plans/" + MONTH + "/" + action;
            // an empty header counts as none (the test setup adds the current version only to a request without it)
            given().header("If-Match", "").post(path).then().statusCode(428).body("code", equalTo("plan.versionMissing"));
            given().header("If-Match", "2001-01-01T00:00:00Z").post(path).then().statusCode(409)
                    .body("code", equalTo("plan.changed"));
        }
    }

    @Test
    void aWindowThatSawAnOlderPlanCannotPlanOrCloseAfterAnotherWindowChangedIt() throws Exception {
        solved();
        String seen = version();
        given().contentType(ContentType.JSON).body(Map.of("personId", "P0002", "date", MONTH.atDay(5).toString(),
                "shiftId", "DR-N", "compRest", false, "pinned", true))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        for (String action : new String[] { "solve", "finalize" }) {
            given().header("If-Match", seen).post("/api/plans/" + MONTH + "/" + action).then().statusCode(409)
                    .body("code", equalTo("plan.changed"));
        }
        // nothing was closed or started by the refused calls
        given().get("/api/plans/" + MONTH).then().statusCode(200).body("plan.status", org.hamcrest.Matchers.not("CLOSED"))
                .body("solving", equalTo(false));
        given().header("If-Match", version()).post("/api/plans/" + MONTH + "/finalize").then().statusCode(200);
        given().post("/api/plans/" + MONTH + "/reopen").then().statusCode(200);
    }
}
