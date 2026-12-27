package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;

import java.time.Duration;
import java.time.YearMonth;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/** Pin and unpin are writes like the others: they carry the revision of the month, an old window is refused. */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class PinRevisionTest {

    static final YearMonth MONTH = YearMonth.of(2063, 5);

    @Inject
    ObjectMapper mapper;

    @Inject
    FakePlanningFacade facade;

    private long revision() {
        return given().get("/api/periods/" + MONTH).then().statusCode(200).extract().jsonPath().getLong("revision");
    }

    @Test
    void pinAndUnpinNeedTheCurrentRevisionOfTheMonth() throws Exception {
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(MONTH)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
        await().atMost(Duration.ofSeconds(20)).until(() -> !facade.isSolving(MONTH) && !given()
                .get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving"));
        for (String action : new String[] { "pin", "unpin" }) {
            String path = "/api/plans/" + MONTH + "/" + action;
            given().post(path).then().statusCode(428).body("code", equalTo("period.revisionMissing"));
            given().header("If-Match", revision() + 1).post(path).then().statusCode(409)
                    .body("code", equalTo("period.conflict"));
            given().header("If-Match", revision()).post(path).then().statusCode(200);
        }
    }
}
