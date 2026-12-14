package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;

import java.time.Duration;
import java.time.YearMonth;
import java.util.List;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.Dataset;
import app.dispofold.model.Rules;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/** The setting of 24 and 31 December as free days through the rules API, and which planned months it makes stale. */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class ChristmasEveNewYearsEveApiTest {

    static final YearMonth NOVEMBER = YearMonth.of(2063, 11);
    static final YearMonth DECEMBER = YearMonth.of(2063, 12);

    @Inject
    ObjectMapper mapper;

    @Inject
    Store store;

    private void solve(YearMonth month) {
        given().contentType(ContentType.JSON).body("{\"timeLimitSeconds\":2}").post("/api/plans/" + month + "/solve")
                .then().statusCode(202);
        await().atMost(Duration.ofSeconds(30))
                .until(() -> !given().get("/api/plans/" + month).then().extract().<Boolean>path("solving"));
    }

    private boolean stale(YearMonth month) {
        return given().get("/api/plans/" + month).then().extract().path("stale");
    }

    private void from(String month) {
        String read = given().get("/api/rules").then().statusCode(200).extract().asString();
        String body = month == null ? read.replaceAll(",\"christmasEveNewYearsEveFrom\":\"[0-9-]+\"", "")
                : read.replaceFirst("\\{", "{\"christmasEveNewYearsEveFrom\":\"" + month + "\",");
        given().contentType(ContentType.JSON).body(body).put("/api/rules").then().statusCode(200);
    }

    @Test
    void theSettingIsSavedWithItsMonthAndMakesOnlyTheDecembersItReachesStale() throws Exception {
        store.saveRules(Rules.defaults());
        Dataset d = TestData.dataset(DECEMBER);
        Dataset both = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), d.history(),
                List.of(TestData.dataset(NOVEMBER).periods().get(0), d.periods().get(0)));
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(both))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        try {
            solve(NOVEMBER);
            solve(DECEMBER);
            assertThat(stale(NOVEMBER)).isFalse();
            assertThat(stale(DECEMBER)).isFalse();

            from("2064-12");
            given().get("/api/rules").then().body("christmasEveNewYearsEveFrom", equalTo("2064-12"));
            assertThat(stale(DECEMBER)).as("the setting starts after this December").isFalse();
            assertThat(stale(NOVEMBER)).isFalse();

            from(null);
            from("2063-12");
            assertThat(stale(DECEMBER)).isTrue();
            assertThat(stale(NOVEMBER)).as("no free days in November").isFalse();

            from(null);
            assertThat(stale(DECEMBER)).as("off again: the fingerprint as before").isFalse();
        } finally {
            store.saveRules(Rules.defaults());
        }
    }

    @Test
    void aMonthThatIsNoMonthIsRefused() {
        String read = given().get("/api/rules").then().statusCode(200).extract().asString();
        given().contentType(ContentType.JSON)
                .body(read.replaceFirst("\\{", "{\"christmasEveNewYearsEveFrom\":\"2063-13\","))
                .put("/api/rules").then().statusCode(400).body("code", equalTo("request.rulesFormat"));
    }
}
