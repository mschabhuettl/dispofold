package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;

import java.time.Duration;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.AbsenceCredit;
import app.dispofold.model.AbsenceType;
import app.dispofold.model.Absence;
import app.dispofold.model.Dataset;
import app.dispofold.model.FreeDayHours;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.Period;
import app.dispofold.model.PlanAssignment;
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

    @Test
    void closingADecemberWritesTheOpenDaysOffAndTheJanuaryTakesThem() throws Exception {
        YearMonth december = YearMonth.of(2066, 12);
        YearMonth january = december.plusMonths(1);
        store.saveRules(Rules.defaults().withChristmasEveNewYearsEveFrom(december));
        Dataset d = TestData.dataset(december);
        List<AbsenceType> types = new ArrayList<>(d.absenceTypes());
        types.add(new AbsenceType("EZ", "Ersatztag 24./31.12.", true, false, false, "#C9B3E6",
                AbsenceCredit.FREE_DAY_HOURS));
        Period jan = new Period(january, List.of(new Absence("P0004", january.atDay(5), "EZ")), List.of(),
                List.of(), List.of());
        Dataset both = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), types, d.people(), d.restrictions(), d.history(), List.of(d.periods().get(0), jan));
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(both))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        try {
            given().contentType(ContentType.JSON)
                    .body(mapper.writeValueAsString(
                            new PlanAssignment("P0004", december.atDay(24), "DR-T", false, false)))
                    .put("/api/plans/" + december + "/cells").then().statusCode(200);
            List<Map<String, Object>> closed = given().post("/api/plans/" + december + "/finalize").then()
                    .statusCode(200).extract().path("find { it.personId == 'P0004' }.freeDaysOpenAfter");
            assertThat(closed).hasSize(1);
            assertThat(given().get("/api/plans/" + december + "/people/P0004").then().extract()
                    .<List<Object>>path("stats.freeDaysOpenAfter")).hasSize(1);
            assertThat(closed.get(0)).containsExactly(Map.entry("date", "2066-12-24"), Map.entry("hours", 12.0f));
            given().get("/api/plans/" + january + "/people/P0004").then().statusCode(200)
                    .body("stats.creditedHours", equalTo(12.0f)).body("stats.freeDaysOpenAfter.size()", equalTo(0));
        } finally {
            given().post("/api/plans/" + december + "/reopen");
            store.saveRules(Rules.defaults());
        }
    }

    @Test
    void anImportCarriesTheOpenDaysOffAndRefusesWrongOnes() throws Exception {
        YearMonth month = YearMonth.of(2067, 3);
        Dataset d = TestData.dataset(month);
        List<FreeDayHours> open = List.of(new FreeDayHours(java.time.LocalDate.of(2066, 12, 31), 7.5));
        HistoryEntry h = d.history().get(0);
        HistoryEntry with = new HistoryEntry(h.personId(), h.month(), h.source(), h.nights(), h.weekendsWorked(),
                h.holidays(), h.unpopular(), h.wishes(), h.wishesMet(), h.hours(), h.hoursAccountAfter(),
                h.compRestBalanceAfter(), h.compRestUsed(), h.compRestEarned(), h.weeklyHours(), open);
        Dataset good = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), List.of(with), d.periods());
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(good))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        given().get("/api/plans/" + month + "/people/" + h.personId()).then().statusCode(200)
                .body("stats.freeDaysOpenAfter[0].hours", equalTo(7.5f));
        HistoryEntry wrong = TestData.with(with, "freeDaysOpenAfter",
                List.of(new FreeDayHours(java.time.LocalDate.of(2066, 12, 31), 25)));
        Dataset bad = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), List.of(wrong), d.periods());
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(bad))
                .post("/api/import/dataset?replace=true").then().statusCode(400)
                .body("errors.find { it.code == 'import.badHistoryValue' }.params.field",
                        equalTo("freeDaysOpenAfter"));
    }
}
