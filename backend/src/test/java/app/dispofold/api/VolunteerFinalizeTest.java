package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.YearMonth;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/** With the real solver: closing a month does not carry the hours account forward for a volunteer. */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class VolunteerFinalizeTest {

    static final YearMonth MONTH = YearMonth.of(2061, 3);

    @Inject
    ObjectMapper mapper;

    @Inject
    app.dispofold.store.Store store;

    private double accountAfter(String person) {
        return store.history().stream()
                .filter(h -> h.personId().equals(person) && h.month().equals(MONTH.toString()))
                .map(app.dispofold.model.HistoryEntry::hoursAccountAfter).findFirst()
                .orElseThrow(() -> new AssertionError("no history entry of " + person));
    }

    private double accountBefore(String person) throws Exception {
        for (JsonNode p : mapper.readTree(given().get("/api/dataset").then().extract().asString()).path("people")) {
            if (p.path("id").asText().equals(person)) {
                return p.path("hoursAccount").asDouble();
            }
        }
        throw new AssertionError(person);
    }

    @Test
    void theAccountOfAVolunteerIsNotCarriedForwardAtClosing() throws Exception {
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(MONTH)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        JsonNode dataset = mapper.readTree(given().get("/api/dataset").then().extract().asString());
        for (JsonNode p : dataset.path("people")) {
            if (p.path("id").asText().equals("P0006")) {
                ((ObjectNode) p).put("volunteer", true);
                given().contentType(ContentType.JSON).header("If-Match", dataset.path("revision").asText()).body(p)
                        .put("/api/dataset/people/P0006").then().statusCode(200);
            }
        }
        given().contentType(ContentType.JSON).body("{\"seed\": 3, \"timeLimitSeconds\": 5}")
                .post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
        await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofMillis(500))
                .until(() -> !given().get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving"));
        // two duties by hand: hours the person worked, not a target
        for (int day : new int[] { 8, 15 }) {
            given().contentType(ContentType.JSON).body("{\"personId\":\"P0006\",\"date\":\"" + MONTH.atDay(day)
                    + "\",\"shiftId\":\"AN-T\"}").put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        }
        double before = accountBefore("P0006");
        given().post("/api/plans/" + MONTH + "/finalize").then().statusCode(200);
        try {
            assertThat(accountAfter("P0006")).isEqualTo(before);
            // the same duties of a person without the flag do move the account
            assertThat(accountAfter("P0001")).isNotEqualTo(accountBefore("P0001"));
        } finally {
            given().post("/api/plans/" + MONTH + "/reopen").then().statusCode(200);
            // the flag is an edit of the master data, which an import does not take back: the next class has none
            JsonNode now = mapper.readTree(given().get("/api/dataset").then().extract().asString());
            for (JsonNode p : now.path("people")) {
                if (p.path("id").asText().equals("P0006")) {
                    ((ObjectNode) p).put("volunteer", false);
                    given().contentType(ContentType.JSON).header("If-Match", now.path("revision").asText()).body(p)
                            .put("/api/dataset/people/P0006").then().statusCode(200);
                }
            }
        }
    }
}
